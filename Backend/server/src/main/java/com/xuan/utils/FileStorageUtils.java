package com.xuan.utils;

import com.xuan.constant.ContentConstant;
import com.xuan.constant.ErrorCodeConstant;
import com.xuan.constant.MessageConstant;
import com.xuan.entity.BlogFile;
import com.xuan.exception.BusinessException;
import com.xuan.handler.FileContent;
import com.xuan.properties.AliOssProperties;
import com.xuan.properties.FileProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.math.BigInteger;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.function.Supplier;

/**
 * 文件存储管理工具类 - 统一封装本地磁盘与阿里云 OSS 的文件写入、可用性校验、流式读取与异常补偿清理
 * 全程采用流式传输与原子移动，严格校验本地规范化路径防目录穿越与软链逃逸，OSS 读写限定于当前配置的 Bucket 与对象前缀，异常时不向客户端暴露磁盘路径或云端原文。
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class FileStorageUtils {

    /**
     * 本地文件存储目录配置属性
     */
    private final FileProperties fileProperties;

    /**
     * 阿里云 OSS 存储桶与前缀配置属性
     */
    private final AliOssProperties aliOssProperties;

    /**
     * 阿里云 OSS 客户端延迟提供器（未启用 OSS 时为空）
     */
    private final ObjectProvider<AliOssUtil> oss;

    /**
     * 校验已登记文件在底层存储中的实际存在性与可读性
     * 调用方需先行完成业务权限检查；文件缺失、不可读或体积与记录不符时抛出 503，不抓取外部链接。
     *
     * @param file 数据库中的文件记录实体
     */
    public void requireAvailable(BlogFile file) {
        // 1. OSS 存储：核对当前启用的 Bucket 一致性与云端对象存在性
        if (ContentConstant.STORAGE_OSS.equals(file.getStorageType())) {
            AliOssUtil client = oss.getIfAvailable();
            if (client == null || !file.getBucket().equals(aliOssProperties.getBucket()) || !client.exists(
                    file.getObjectKey())) {
                throw unavailable();
            }
            return;
        }

        // 2. 本地存储：校验真实路径在根目录内、为可读常规文件且实际字节数与数据库记录一致
        try {
            Path target = localTarget(file);
            if (!Files.isRegularFile(target) || !Files.isReadable(target)
                    || file.getSizeBytes().signum() <= 0 || !file.getSizeBytes()
                    .equals(BigInteger.valueOf(Files.size(target)))) {
                throw unavailable();
            }
        } catch (IOException exception) {
            throw unavailable("校验本地文件", file.getFileId(), exception);
        }
    }

    /**
     * 在本地存储根目录下创建上传临时文件
     * 与最终目标目录处于同一文件系统内，保证后续本地落盘可执行 ATOMIC_MOVE 原子移动。
     *
     * @return 新建的临时文件路径
     */
    public Path temporary() {
        try {
            Files.createDirectories(fileProperties.getLocalRoot());
            return Files.createTempFile(fileProperties.getLocalRoot().toRealPath(), ".upload-", ".tmp");
        } catch (IOException exception) {
            throw unavailable("创建上传临时文件", null, exception);
        }
    }

    /**
     * 将已通过校验的临时文件持久化至 OSS 或本地存储目录
     * 按文件分类（或公开图片目录）与服务端随机令牌生成存储键，绝不使用用户原始文件名拼接路径。
     *
     * @param temporary 待落盘的临时文件路径
     * @param extension 校验后的小写扩展名
     * @param file 待回填存储类型、Bucket 与对象键的文件记录
     * @param publicImage 是否作为公开展示图片存放于公开图片分类目录
     */
    public void store(Path temporary, String extension, BlogFile file, boolean publicImage) {
        // 1. 启用 OSS 时直接按文件流上传至私有 Bucket，避免将大文件整包载入堆内存
        AliOssUtil client = oss.getIfAvailable();
        if (client != null) {
            file.setStorageType(ContentConstant.STORAGE_OSS);
            file.setBucket(aliOssProperties.getBucket());
            try (InputStream input = Files.newInputStream(temporary)) {
                long size = Files.size(temporary);
                file.setObjectKey(client.upload(input, size, extension, publicImage));
            } catch (IOException exception) {
                throw unavailable("读取上传临时文件", file.getFileId(), exception);
            }
            return;
        }

        // 2. 本地存储模式：按分类生成随机对象键并通过原子移动落盘
        file.setStorageType(ContentConstant.STORAGE_LOCAL);
        file.setBucket("");
        String category = publicImage ? FileUtils.PUBLIC_IMAGE_CATEGORY : FileUtils.getFileCategory(extension);
        file.setObjectKey(category + "/" + TokenUtils.random() + "." + extension);
        try {
            Path target = localTarget(file);
            Files.createDirectories(target.getParent());
            Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException exception) {
            // 移动失败说明目标文件不属于本次上传，清空 objectKey 以免补偿逻辑误删已有文件
            file.setObjectKey(null);
            throw unavailable("保存本地文件", file.getFileId(), exception);
        }
    }

    /**
     * 获取当前启用 OSS Bucket 中文件的 CDN 访问地址
     * 非当前 Bucket 或本地存储文件返回 null，由上层沿用本站受控读取路径。
     *
     * @param file 数据库文件记录
     * @return CDN 访问地址；不满足条件时返回 null
     */
    public String cdnUrl(BlogFile file) {
        if (file == null || !ContentConstant.STORAGE_OSS.equals(file.getStorageType())
                || file.getBucket() == null || !file.getBucket().equals(aliOssProperties.getBucket())) {
            return null;
        }
        AliOssUtil client = oss.getIfAvailable();
        return client == null ? null : client.cdnUrl(file.getObjectKey());
    }

    /**
     * 根据服务端存储的对象键前缀判断该文件是否属于公开展示图片
     *
     * @param file 数据库文件记录
     * @return 位于公开图片目录下返回 true，否则返回 false
     */
    public boolean isPublicImage(BlogFile file) {
        String prefix = ContentConstant.STORAGE_OSS.equals(file.getStorageType()) ? aliOssProperties.getKeyPrefix() : "";
        return file.getObjectKey().startsWith(prefix + FileUtils.PUBLIC_IMAGE_CATEGORY + "/");
    }

    /**
     * 构建标准文件流式读取描述（不允许直接重定向到 CDN）
     * 不将文件内容整包读入内存；文件缺失、体积超限或实际大小变更时抛出 503。
     *
     * @param file 数据库文件记录
     * @param displayName 响应头中使用的展示文件名
     * @return 文件内容读取器
     */
    public FileContent open(BlogFile file, String displayName) {
        return open(file, displayName, false);
    }

    /**
     * 构建已通过公开引用校验的音乐文件读取描述（配置 CDN 时允许 302 跳转）
     *
     * @param file 数据库文件记录
     * @return 音乐文件内容读取器
     */
    public FileContent openPublicMusic(BlogFile file) {
        return open(file, file.getOriginalName(), true);
    }

    /**
     * 校验文件元数据与底层存储状态并组装 {@link FileContent} 读取描述
     *
     * @param file 数据库文件记录
     * @param displayName 展示文件名
     * @param allowRedirect 是否允许在配置 CDN 时填充跳转地址
     * @return 可用于流式写出的文件内容对象
     */
    private FileContent open(BlogFile file, String displayName, boolean allowRedirect) {
        // 1. 核对扩展名对应大小上限与 MIME 类型一致性，防止被篡改的脏记录绕过限制
        String key = file.getObjectKey();
        String extension = key == null ? "" : key.substring(key.lastIndexOf('.') + 1);
        int limit = FileUtils.maxBytes(extension);
        if (file.getSizeBytes() == null || file.getSizeBytes().signum() < 0
                || file.getSizeBytes().compareTo(BigInteger.valueOf(limit)) > 0
                || !file.getMimeType().equals(FileUtils.mimeType(extension))) {
            throw unavailable();
        }
        long sizeBytes = file.getSizeBytes().longValueExact();

        // 2. OSS 存储：按需提供完整流、字节区间流工厂以及可选 CDN 重定向地址
        if (ContentConstant.STORAGE_OSS.equals(file.getStorageType())) {
            AliOssUtil client = ossClient(file);
            return FileContent.builder()
                    .redirectUrl(allowRedirect ? client.cdnUrl(key) : null)
                    .name(displayName)
                    .mimeType(file.getMimeType())
                    .sizeBytes(sizeBytes)
                    .openStream(() -> openOss(() -> client.open(key)))
                    .openRange((start, end) -> openOss(() -> client.openRange(key, start, end)))
                    .build();
        }

        // 3. 本地存储：核对文件可读且磁盘实际体积与记录一致后返回本地路径描述
        try {
            Path target = localTarget(file);
            if (!Files.isRegularFile(target) || !Files.isReadable(target)
                    || Files.size(target) != sizeBytes) {
                throw unavailable();
            }
            return FileContent.builder()
                    .name(displayName)
                    .mimeType(file.getMimeType())
                    .sizeBytes(sizeBytes)
                    .localPath(target)
                    .build();
        } catch (IOException exception) {
            throw unavailable("打开本地文件", file.getFileId(), exception);
        }
    }

    /**
     * 幂等删除底层存储中的文件对象
     * 目标已不存在时按成功处理，支持数据库事务回滚或删除重试场景。
     *
     * @param file 待删除的文件记录
     */
    public void delete(BlogFile file) {
        if (ContentConstant.STORAGE_OSS.equals(file.getStorageType())) {
            ossClient(file).delete(file.getObjectKey());
            return;
        }
        try {
            Files.deleteIfExists(localTarget(file));
        } catch (IOException exception) {
            throw unavailable("删除本地文件", file.getFileId(), exception);
        }
    }

    /**
     * 清理上传临时文件及事务回滚后残留的已持久化对象
     * 补偿删除失败时仅记录脱敏告警日志并继续清理临时文件，不对外抛出掩盖原始业务异常。
     *
     * @param temporary 上传过程创建的临时文件路径，可为 null
     * @param stored 已落盘需回滚清理的文件记录，可为 null
     */
    public void cleanup(Path temporary, BlogFile stored) {
        // 1. 补偿删除已写入目标存储的文件对象
        try {
            if (stored != null && stored.getObjectKey() != null) {
                delete(stored);
            }
        } catch (RuntimeException exception) {
            log.warn("上传补偿删除失败，文件id={}", stored == null ? null : stored.getFileId());
        }

        // 2. 无论对象补偿是否成功，均继续清理本地临时文件防止磁盘泄漏
        try {
            if (temporary != null) {
                Files.deleteIfExists(temporary);
            }
        } catch (IOException exception) {
            logFailure("清理上传临时文件", null, exception);
        }
    }

    /**
     * 包装 OSS 输入流打开调用，将对象缺失或存储不可用统一转换为 503 文件不可用异常
     *
     * @param reader 底层 OSS 流打开回调
     * @return 远端对象输入流
     */
    private InputStream openOss(Supplier<InputStream> reader) {
        try {
            return reader.get();
        } catch (BusinessException exception) {
            if (exception.getStatus() != HttpStatus.NOT_FOUND.value()
                    && exception.getStatus() != HttpStatus.SERVICE_UNAVAILABLE.value()) {
                throw exception;
            }
            BusinessException failure = unavailable();
            failure.initCause(exception);
            throw failure;
        }
    }

    /**
     * 获取当前可用的 OSS 客户端并核对文件记录所属 Bucket 与系统配置一致
     * 防止跨 Bucket 越权读取或删除其他存储空间中的对象。
     *
     * @param file 数据库文件记录
     * @return 校验通过的 OSS 客户端工具
     */
    private AliOssUtil ossClient(BlogFile file) {
        AliOssUtil client = oss.getIfAvailable();
        if (client == null || !aliOssProperties.getBucket().equals(file.getBucket())) {
            throw unavailable();
        }
        return client;
    }

    /**
     * 解析并安全校验本地存储文件的物理路径
     * 校验对象键格式、禁止符号链接，并验证文件或最近已存在父目录的真实路径严格位于本地根目录内，防范路径穿越与软链逃逸。
     *
     * @param file 数据库文件记录
     * @return 校验通过的本地目标路径
     * @throws IOException 解析真实路径失败时抛出
     */
    private Path localTarget(BlogFile file) throws IOException {
        // 1. 校验记录标记为本地存储、Bucket 为空且对象键合法
        if (!ContentConstant.STORAGE_LOCAL.equals(file.getStorageType()) || !"".equals(file.getBucket())
                || file.getObjectKey() == null
                || !FileUtils.validObjectKey(file.getObjectKey())) {
            throw unavailable();
        }

        // 2. 定位根目录及最近存在的祖先目录（支持首次创建子目录或重试删除时的越界防护）
        Path root = fileProperties.getLocalRoot().toRealPath();
        Path target = root.resolve(file.getObjectKey()).normalize();
        Path parent = target.getParent();
        while (!Files.exists(parent, LinkOption.NOFOLLOW_LINKS)) {
            parent = parent.getParent();
        }

        // 3. 拦截根目录越界、符号链接及非常规文件
        if (!target.startsWith(root) || !parent.toRealPath().startsWith(root)
                || Files.isSymbolicLink(target)
                || (Files.exists(target, LinkOption.NOFOLLOW_LINKS)
                && (!target.toRealPath().startsWith(root) || !Files.isRegularFile(target)))) {
            throw unavailable();
        }
        return target;
    }

    /**
     * 构造统一的文件存储不可用 503 异常（绝不以空内容伪装成功）
     *
     * @return 503 存储不可用业务异常
     */
    private BusinessException unavailable() {
        return new BusinessException(HttpStatus.SERVICE_UNAVAILABLE.value(), ErrorCodeConstant.SERVICE_UNAVAILABLE, MessageConstant.REFERENCED_FILE_STORAGE_UNAVAILABLE);
    }

    /**
     * 记录本地存储 IO 故障并包装为 503 业务异常，保留根因供内部排查
     *
     * @param action 发生故障的操作名称
     * @param fileId 相关文件 ID，可为 null
     * @param cause 底层 IO 异常
     * @return 携带根因的 503 业务异常
     */
    private BusinessException unavailable(String action, Long fileId, IOException cause) {
        logFailure(action, fileId, cause);
        BusinessException failure = unavailable();
        failure.initCause(cause);
        return failure;
    }

    /**
     * 输出脱敏后的文件存储失败日志
     * 仅打印操作名、文件 ID、异常类型与首行调用位置，避开可能包含宿主机真实磁盘路径的异常消息。
     *
     * @param action 发生故障的操作名称
     * @param fileId 相关文件 ID，可为 null
     * @param cause 底层 IO 异常
     */
    private void logFailure(String action, Long fileId, IOException cause) {
        StackTraceElement[] frames = cause.getStackTrace();
        log.error("文件存储失败，操作={}，文件id={}，原因类型={}，位置={}", action, fileId,
                cause.getClass().getName(), frames.length == 0 ? null : frames[0]);
    }
}
