package com.xuan.utils;

import com.aliyun.oss.ClientException;
import com.aliyun.oss.OSS;
import com.aliyun.oss.OSSException;
import com.aliyun.oss.model.CannedAccessControlList;
import com.aliyun.oss.model.GetObjectRequest;
import com.aliyun.oss.model.ObjectMetadata;
import com.aliyun.oss.model.PutObjectRequest;
import com.xuan.constant.ErrorCodeConstant;
import com.xuan.constant.MessageConstant;
import com.xuan.exception.BusinessException;
import com.xuan.properties.AliOssProperties;

import java.io.InputStream;

/**
 * 阿里云 OSS 工具类 - 提供对象存储的流式上传、区间读取、存在性检查、删除与 CDN 地址生成能力
 * 所有对象名均由服务端按随机令牌生成并强制限定在配置前缀目录内，新上传对象统一设为私有 ACL。
 */
public class AliOssUtil {

    /**
     * 系统日志记录器（仅输出脱敏后的错误码与请求 ID）
     */
    private static final System.Logger LOGGER = System.getLogger(AliOssUtil.class.getName());

    /**
     * 由 Spring 容器管理生命周期并负责关闭的 OSS SDK 客户端
     */
    private final OSS oss;

    /**
     * 存放本站文件的目标存储桶名称
     */
    private final String bucket;

    /**
     * 本应用在存储桶内独占的对象键目录前缀
     */
    private final String prefix;

    /**
     * 可选的公开加速 CDN 域名（为空时回退由应用服务端代理读取）
     */
    private final String cdnDomain;

    /**
     * 初始化阿里云 OSS 工具实例
     * 构造时校验启用态配置完整性，不保留明文访问密钥，底层 SDK 客户端交由容器统一销毁。
     *
     * @param oss        由容器管理的 OSS SDK 客户端
     * @param properties 阿里云 OSS 配置属性
     */
    public AliOssUtil(OSS oss, AliOssProperties properties) {
        properties.validateEnabled();
        this.oss = oss;
        this.bucket = properties.getBucket();
        this.prefix = properties.getKeyPrefix();
        this.cdnDomain = properties.getCdnDomain();
    }

    /**
     * 流式上传文件到阿里云 OSS
     * 避免将大文件整包载入堆内存，调用方须自行关闭输入流；上传异常时会尽力清理云端可能残留的半成品对象。
     *
     * @param input         待上传的文件输入流
     * @param contentLength 已确认的非空字节长度，须不超过该文件类型允许上限
     * @param extension     已与真实内容校验一致的小写扩展名，不使用客户端原始文件名
     * @param publicImage   是否归类到公开图片目录（OSS 对象本身仍强制设为私有）
     * @return 上传确认成功后的完整对象键（前缀/分类目录/随机文件名.扩展名）
     * @throws BusinessException 参数超限或非法抛出 400；云端上传失败抛出 503
     */
    public String upload(InputStream input, long contentLength, String extension, boolean publicImage) {
        // 1. 校验输入流与字节大小上限，按用途拼装服务端随机对象键
        if (input == null || contentLength <= 0 || contentLength > FileUtils.maxBytes(extension)) {
            throw new BusinessException(400, ErrorCodeConstant.VALIDATION_ERROR, MessageConstant.INVALID_OSS_UPLOAD);
        }
        String category = publicImage ? FileUtils.PUBLIC_IMAGE_CATEGORY : FileUtils.getFileCategory(extension);
        String key = prefix + category + "/" + TokenUtils.random() + "." + extension;
        // 2. 构建对象元数据：声明长度、MIME 类型并强制设为私有 ACL，防止继承桶公开策略
        ObjectMetadata metadata = new ObjectMetadata();
        metadata.setContentLength(contentLength);
        metadata.setContentType(FileUtils.mimeType(extension));
        metadata.setObjectAcl(CannedAccessControlList.Private);
        // 3. 执行流式上传，失败时记录脱敏日志并尝试回滚删除可能已落盘的云端对象
        try {
            oss.putObject(new PutObjectRequest(bucket, key, input, metadata));
            return key;
        } catch (OSSException | ClientException exception) {
            logFailure("OSS 上传失败", exception);
            // 3.1. 云端可能已保存文件但响应丢失，按本次随机对象键尝试补偿清理
            try {
                oss.deleteObject(bucket, key);
            } catch (OSSException | ClientException cleanupFailure) {
                logFailure("OSS 上传失败后的对象清理失败", cleanupFailure);
            }
            throw unavailable();
        }
    }

    /**
     * 打开 OSS 私有对象完整读取流
     * 调用前须完成业务权限校验，使用完毕后调用方必须关闭返回流以释放底层 HTTP 连接。
     *
     * @param key 来自数据库的本站对象键，禁止传入 URL、路径穿越或其他前缀
     * @return 待调用方关闭的对象输入流
     * @throws BusinessException 对象键非法抛出 400；对象不存在抛出 404；云端访问异常抛出 503
     */
    public InputStream open(String key) {
        requireKey(key);
        return openObject(new GetObjectRequest(bucket, key));
    }

    /**
     * 按字节闭区间打开 OSS 对象读取流
     * 支持音视频断点续传与 Range 请求，避免从头下载起点之前的无关字节。
     *
     * @param key   对象存储键
     * @param start 起始字节偏移量（含）
     * @param end   结束字节偏移量（含）
     * @return 由调用方负责关闭的指定字节区间输入流
     * @throws BusinessException 对象键非法抛出 400；对象不存在抛出 404；云端访问异常抛出 503
     */
    public InputStream openRange(String key, long start, long end) {
        requireKey(key);
        GetObjectRequest request = new GetObjectRequest(bucket, key);
        request.setRange(start, end);
        return openObject(request);
    }

    /**
     * 校验对象键并拼接对应的 HTTPS CDN 访问地址
     * 未配置自定义加速域名时返回 null，交由应用服务端中转输出。
     *
     * @param key 对象存储键
     * @return 拼接后的 CDN HTTPS 地址；未配置 CDN 域名时返回 null
     * @throws BusinessException 对象键非法时抛出 400
     */
    public String cdnUrl(String key) {
        requireKey(key);
        return cdnDomain == null || cdnDomain.isEmpty() ? null : "https://" + cdnDomain + "/" + key;
    }

    /**
     * 执行 OSS 对象读取并区分对象缺失与存储服务故障
     *
     * @param request 已构造完成的 OSS 读取请求
     * @return 对象内容输入流
     * @throws BusinessException 云端返回 NoSuchKey 时抛出 404；其余故障抛出 503
     */
    private InputStream openObject(GetObjectRequest request) {
        try {
            return oss.getObject(request).getObjectContent();
        } catch (OSSException exception) {
            if ("NoSuchKey".equals(exception.getErrorCode())) {
                throw new BusinessException(404, ErrorCodeConstant.NOT_FOUND, MessageConstant.FILE_NOT_FOUND);
            }
            throw unavailable("打开 OSS 文件", exception);
        } catch (ClientException exception) {
            throw unavailable("打开 OSS 文件", exception);
        }
    }

    /**
     * 检查指定对象在 OSS 存储桶中是否存在
     * 仅发起元信息探测，不下载对象内容，也不访问任何外部 URL。
     *
     * @param key 对象存储键
     * @return 对象存在返回 true，否则返回 false
     * @throws BusinessException 对象键非法抛出 400；云端检查失败抛出 503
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
     * 删除指定的 OSS 对象文件
     * 调用方需先确认数据库无业务引用再执行物理删除。
     *
     * @param key 对象存储键
     * @throws BusinessException 对象键非法抛出 400；云端删除失败抛出 503
     */
    public void delete(String key) {
        requireKey(key);
        try {
            oss.deleteObject(bucket, key);
        } catch (OSSException | ClientException exception) {
            throw unavailable("删除 OSS 文件", exception);
        }
    }

    /**
     * 记录脱敏失败日志并构造保留原始 cause 的 503 业务异常
     *
     * @param action    当前执行的操作描述
     * @param exception OSS SDK 抛出的运行时异常
     * @return 封装后的 503 服务不可用异常
     */
    private BusinessException unavailable(String action, RuntimeException exception) {
        logFailure(action, exception);
        BusinessException failure = unavailable();
        failure.initCause(exception);
        return failure;
    }

    /**
     * 输出脱敏后的 OSS 故障日志
     * 仅记录错误码、EC、异常类型与 RequestId，绝不打印响应正文、签名或存储路径。
     *
     * @param action    当前执行的操作描述
     * @param exception OSS 服务端或客户端异常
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
     * 过滤日志标识字段，防止日志注入或输出异常格式内容
     *
     * @param value 原始错误码或请求 ID
     * @return 符合安全字符集的单行标识，不合法或为空时返回 "-"
     */
    private String logIdentifier(String value) {
        return value != null && value.matches("[A-Za-z0-9_-]{1,80}") ? value : "-";
    }

    /**
     * 严格校验对象键归属本站前缀且格式合法
     * 不做 URL 解码或路径归一化宽松放行，防止路径穿越和跨目录访问。
     *
     * @param key 待校验的对象键
     * @throws BusinessException 对象键不合法时抛出 400 校验异常
     */
    private void requireKey(String key) {
        if (!FileUtils.validOssKey(key, prefix)) {
            throw new BusinessException(400, ErrorCodeConstant.VALIDATION_ERROR, MessageConstant.INVALID_OBJECT_KEY);
        }
    }

    /**
     * 构造统一的 OSS 服务不可用业务异常
     * 仅返回面向用户的通用提示，不泄露 SDK 异常细节、签名、Bucket 或内部地址。
     *
     * @return 503 状态码的对象存储不可用异常
     */
    private BusinessException unavailable() {
        return new BusinessException(503, ErrorCodeConstant.SERVICE_UNAVAILABLE, MessageConstant.OBJECT_STORAGE_UNAVAILABLE);
    }
}
