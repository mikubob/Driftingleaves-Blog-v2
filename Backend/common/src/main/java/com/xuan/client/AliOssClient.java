package com.xuan.client;

import com.aliyun.oss.ClientException;
import com.aliyun.oss.OSS;
import com.aliyun.oss.OSSException;
import com.aliyun.oss.model.CannedAccessControlList;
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

/**
 * OSS 文件客户端，文件名由服务端生成，只读写指定前缀，不提供公开直链。
 */
public class AliOssClient {

    private static final System.Logger LOGGER = System.getLogger(AliOssClient.class.getName());

    private final OSS oss;
    private final String bucket;
    private final String prefix;

    /**
     * 初始化 OSS 文件客户端，不保留明文凭据，SDK 由容器关闭。
     */
    public AliOssClient(OSS oss, AliOssProperties properties) {
        properties.validateEnabled();
        this.oss = oss;
        this.bucket = properties.getBucket();
        this.prefix = properties.getKeyPrefix();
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
        try {
            return oss.getObject(bucket, key).getObjectContent();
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
        if (key == null || key.length() > 512 || !key.startsWith(prefix)
                || !FileUtils.validObjectKey(key.substring(prefix.length()))) {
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
