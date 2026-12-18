package com.xuan.client;

import com.aliyun.oss.ClientException;
import com.aliyun.oss.HttpMethod;
import com.aliyun.oss.OSS;
import com.aliyun.oss.OSSException;
import com.aliyun.oss.model.CannedAccessControlList;
import com.aliyun.oss.model.GeneratePresignedUrlRequest;
import com.aliyun.oss.model.GetObjectRequest;
import com.aliyun.oss.model.ObjectMetadata;
import com.aliyun.oss.model.PutObjectRequest;
import com.xuan.constant.ErrorCode;
import com.xuan.constant.FileMessages;
import com.xuan.exception.BusinessException;
import com.xuan.properties.AliOssProperties;
import com.xuan.utils.FileUtils;
import com.xuan.utils.TokenUtils;
import jakarta.servlet.http.HttpServletResponse;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.net.URI;
import java.net.URL;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.Locale;

/**
 * OSS 文件客户端，文件名由服务端生成，只读写指定前缀。
 */
public class AliOssClient {

    private static final System.Logger LOGGER = System.getLogger(AliOssClient.class.getName());

    /** 由容器负责关闭的 OSS 客户端。 */
    private final OSS oss;
    /** 存放本站文件的存储桶。 */
    private final String bucket;
    /** 应用在桶内的对象键前缀。 */
    private final String prefix;
    /** 公开文件使用的加速域名。 */
    private final String cdnDomain;
    /** 是否使用公网访问端点。 */
    private final boolean publicEndpoint;

    /**
     * 初始化 OSS 文件客户端，不保留明文凭据，SDK 由容器关闭。
     *
     * @param oss 由容器管理的 OSS 客户端
     * @param properties 对象存储配置
     */
    public AliOssClient(OSS oss, AliOssProperties properties) {
        properties.validateEnabled();
        this.oss = oss;
        this.bucket = properties.getBucket();
        this.prefix = properties.getKeyPrefix();
        this.cdnDomain = properties.getCdnDomain();
        // 只公开阿里云标准公网域名，内网地址、IP 和自定义源站继续中转。
        String host = URI.create(properties.getEndpoint()).getHost().toLowerCase(Locale.ROOT);
        this.publicEndpoint = host.matches("oss-[a-z0-9-]+\\.aliyuncs\\.com")
                && !host.endsWith("-internal.aliyuncs.com");
    }

    /**
     * 上传字节数组到 OSS，委托流式上传接口完成，文件类型、归属和数据库失败后的清理由业务层负责。
     *
     * @param bytes 非空且已按类型限长的文件内容
     * @param extension 已与内容识别一致的受支持扩展名，不使用原文件名
     * @param publicImage 是否通过公开图片接口读取，OSS 对象仍设为私有
     * @return 专属前缀/分类目录/随机文件名，只有确认上传成功才返回
     */
    public String upload(byte[] bytes, String extension, boolean publicImage) {
        if (bytes == null) {
            throw new BusinessException(HttpServletResponse.SC_BAD_REQUEST, ErrorCode.VALIDATION_ERROR, FileMessages.INVALID_OSS_UPLOAD);
        }
        return upload(new ByteArrayInputStream(bytes), bytes.length, extension, publicImage);
    }

    /**
     * 流式上传文件到 OSS，不将大文件整包载入堆内存；调用方负责关闭输入流。
     *
     * @param input 待上传的文件输入流
     * @param contentLength 已确认的非空字节长度，须不超过对应类型上限
     * @param extension 已与内容识别一致的受支持扩展名，不使用原文件名
     * @param publicImage 是否通过公开图片接口读取，OSS 对象仍设为私有
     * @return 专属前缀/分类目录/随机文件名，只有确认上传成功才返回
     */
    public String upload(InputStream input, long contentLength, String extension, boolean publicImage) {
        if (input == null || contentLength <= 0 || contentLength > FileUtils.maxBytes(extension)) {
            throw new BusinessException(HttpServletResponse.SC_BAD_REQUEST, ErrorCode.VALIDATION_ERROR, FileMessages.INVALID_OSS_UPLOAD);
        }
        String category = publicImage ? FileUtils.PUBLIC_IMAGE_CATEGORY : FileUtils.getFileCategory(extension);
        String key = prefix + category + "/" + TokenUtils.random() + "." + extension;
        ObjectMetadata metadata = new ObjectMetadata();
        metadata.setContentLength(contentLength);
        metadata.setContentType(FileUtils.mimeType(extension));
        // 新对象一律设为私有，避免继承公开读取设置；不改 Bucket 或已有对象的 ACL。
        metadata.setObjectAcl(CannedAccessControlList.Private);
        try {
            oss.putObject(new PutObjectRequest(bucket, key, input, metadata));
            return key;
        } catch (OSSException | ClientException exception) {
            logFailure("OSS 上传失败", exception);
            // 云端可能已保存文件但响应丢失，按本次随机文件名尝试删除。
            try {
                oss.deleteObject(bucket, key);
            } catch (OSSException | ClientException cleanupFailure) {
                logFailure("OSS 上传失败后的对象清理失败", cleanupFailure);
            }
            throw unavailable();
        }
    }

    /**
     * 打开 OSS 私有文件，调用前先检查权限，使用后必须关闭流以释放连接。
     *
     * @param key 来自数据库的本站对象键，禁止 URL、路径穿越及其他前缀
     * @return 待关闭的对象流；不存在返回 404，云端失败返回 503
     */
    public InputStream open(String key) {
        requireKey(key);
        return openObject(new GetObjectRequest(bucket, key));
    }

    /**
     * 打开包含首尾字节的 OSS 区间，避免下载起点之前的数据。
     *
     * @param key 对象存储键
     * @param start 起始字节偏移量
     * @param end 结束字节偏移量
     * @return 由调用方关闭的指定区间输入流
     */
    public InputStream openRange(String key, long start, long end) {
        requireKey(key);
        GetObjectRequest request = new GetObjectRequest(bucket, key);
        request.setRange(start, end);
        return openObject(request);
    }

    /**
     * 生成已公开音频的读取地址，签名失败时让调用方继续使用原有文件流。
     *
     * @param key 对象存储键
     * @param mimeType 文件媒体类型
     * @param fileName 响应使用的文件名
     * @param ttl 签名有效期
     * @return 公开读取地址，无法生成时返回 null
     */
    public String publicReadUrl(String key, String mimeType, String fileName, Duration ttl) {
        requireKey(key);
        if (cdnDomain != null && !cdnDomain.isEmpty()) {
            return "https://" + cdnDomain + "/" + key;
        }
        if (!publicEndpoint) {
            return null;
        }

        try {
            // 阿里云默认公网域名禁止用查询参数覆盖响应头，依赖上传时已写入对象的 Content-Type。
            GeneratePresignedUrlRequest request = new GeneratePresignedUrlRequest(bucket, key, HttpMethod.GET);
            request.setExpiration(Date.from(Instant.now().plus(ttl)));
            URL url = oss.generatePresignedUrl(request);
            return "https".equals(url.getProtocol()) ? url.toExternalForm() : null;
        } catch (RuntimeException exception) {
            LOGGER.log(System.Logger.Level.WARNING, "音频签名失败，改用文件流，异常类型={0}",
                    exception.getClass().getSimpleName());
            return null;
        }
    }

    /** 执行一次读取，区分对象缺失和存储故障。 */
    private InputStream openObject(GetObjectRequest request) {
        try {
            return oss.getObject(request).getObjectContent();
        } catch (OSSException exception) {
            if ("NoSuchKey".equals(exception.getErrorCode())) {
                throw new BusinessException(HttpServletResponse.SC_NOT_FOUND, ErrorCode.NOT_FOUND, FileMessages.FILE_NOT_FOUND);
            }
            throw unavailable("打开 OSS 文件", exception);
        } catch (ClientException exception) {
            throw unavailable("打开 OSS 文件", exception);
        }
    }

    /**
     * 检查 OSS 文件是否存在，不下载内容或访问外部链接。
     *
     * @param key 对象存储键
     * @return 对象是否存在
     */
    public boolean exists(String key) {
        requireKey(key);
        try {
            return oss.doesObjectExist(bucket, key);
        } catch (OSSException | ClientException exception) {
            throw unavailable("检查 OSS 文件", exception);
        }
    }

    /**
     * 删除 OSS 文件，业务层先确认无人引用，云端删除失败时报错。
     *
     * @param key 对象存储键
     */
    public void delete(String key) {
        requireKey(key);
        try {
            oss.deleteObject(bucket, key);
        } catch (OSSException | ClientException exception) {
            throw unavailable("删除 OSS 文件", exception);
        }
    }

    /** 记录脱敏错误并保留原始异常。 */
    private BusinessException unavailable(String action, RuntimeException exception) {
        logFailure(action, exception);
        BusinessException failure = unavailable();
        failure.initCause(exception);
        return failure;
    }

    /**
     * 记录失败的错误编号和请求 ID，不记录响应正文、签名或存储路径。
     */
    private void logFailure(String action, RuntimeException exception) {
        if (exception instanceof OSSException error) {
            LOGGER.log(System.Logger.Level.ERROR, "{0}，错误码={1}，EC={2}，RequestId={3}",
                    action, logIdentifier(error.getErrorCode()), logIdentifier(error.getEC()),
                    logIdentifier(error.getRequestId()));
            return;
        }
        ClientException error = (ClientException) exception;
        Throwable cause = error.getCause();
        LOGGER.log(System.Logger.Level.ERROR, "{0}，客户端错误码={1}，原因类型={2}，RequestId={3}",
                action, logIdentifier(error.getErrorCode()), cause == null ? "-" : cause.getClass().getSimpleName(),
                logIdentifier(error.getRequestId()));
    }

    /**
     * OSS 错误编号只记录单行标识，丢弃空值和异常格式。
     */
    private String logIdentifier(String value) {
        return value != null && value.matches("[A-Za-z0-9_-]{1,80}") ? value : "-";
    }

    /**
     * 检查 OSS 文件路径，只接受完整合法的对象键，不通过解码或整理路径放宽检查。
     */
    private void requireKey(String key) {
        if (!FileUtils.validOssKey(key, prefix)) {
            throw new BusinessException(HttpServletResponse.SC_BAD_REQUEST, ErrorCode.VALIDATION_ERROR, FileMessages.INVALID_OBJECT_KEY);
        }
    }

    /**
     * 返回 OSS 服务错误，不带 SDK 异常、签名、Bucket 或内部地址。
     */
    private BusinessException unavailable() {
        return new BusinessException(HttpServletResponse.SC_SERVICE_UNAVAILABLE, ErrorCode.SERVICE_UNAVAILABLE, FileMessages.OBJECT_STORAGE_UNAVAILABLE);
    }
}
