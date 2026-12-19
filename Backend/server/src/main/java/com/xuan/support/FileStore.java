package com.xuan.support;

import com.xuan.constant.ContentConstant;
import com.xuan.constant.ErrorCodeConstant;
import com.xuan.constant.MessageConstant;
import com.xuan.entity.BlogFile;
import com.xuan.exception.BusinessException;
import com.xuan.integration.AliOssClient;
import com.xuan.model.FileContent;
import com.xuan.properties.AliOssProperties;
import com.xuan.properties.FileProperties;
import com.xuan.utils.FileUtils;
import com.xuan.utils.TokenUtils;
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
import java.time.Duration;
import java.util.function.Supplier;

/**
 * 文件存储，统一读写本地和 OSS 文件，检查路径、文件可用性并处理失败清理。
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class FileStore {

    private final FileProperties fileProperties;
    private final AliOssProperties aliOssProperties;
    private final ObjectProvider<AliOssClient> oss;

    /**
     * 检查文件是否可用，调用前先锁住文件并检查权限；文件缺失或不可读时返回 503，不抓取外部链接。
     *
     * @param file 数据库中的文件资料，不能使用客户端传入的存储路径或 Bucket
     */
    public void requireAvailable(BlogFile file) {
        // 1. 检查对象存储配置和对象可用性
        if (ContentConstant.STORAGE_OSS.equals(file.getStorageType())) {
            AliOssClient client = oss.getIfAvailable();
            if (client == null || !file.getBucket().equals(aliOssProperties.getBucket()) || !client.exists(
                    file.getObjectKey())) {
                throw unavailable();
            }
            return;
        }
        // 2. 本地文件须可读且大小与记录一致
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
     * 创建上传临时文件，放在存储根目录，保证后续移动在同一个文件系统内完成。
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
     * 保存已校验的文件，按类型分目录，使用服务端随机文件名，不使用展示名称作为路径。
     *
     * @param temporary 临时文件路径
     * @param extension 服务端确认的扩展名
     * @param file 文件资料和存储位置
     * @param publicImage 是否作为公开展示图保存
     */
    public void store(Path temporary, String extension, BlogFile file, boolean publicImage) {
        // 1. 启用 OSS 时直接流式上传至私有 Bucket，不把大文件读入堆内存，不返回云端直链。
        AliOssClient client = oss.getIfAvailable();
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

        // 2. 未启用 OSS 时按类型分目录原子移动到本地存储目录。
        file.setStorageType(ContentConstant.STORAGE_LOCAL);
        file.setBucket("");
        String category = publicImage ? FileUtils.PUBLIC_IMAGE_CATEGORY : FileUtils.getFileCategory(extension);
        file.setObjectKey(category + "/" + TokenUtils.random() + "." + extension);
        try {
            Path target = localTarget(file);
            Files.createDirectories(target.getParent());
            Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException exception) {
            // 移动失败时目标不属于本次上传，补偿只能清理临时文件。
            file.setObjectKey(null);
            throw unavailable("保存本地文件", file.getFileId(), exception);
        }
    }

    /**
     * 根据服务端保存的目录区分公开图片和普通附件。
     *
     * @param file 文件资料和存储位置
     * @return 是否位于公开展示图目录
     */
    public boolean isPublicImage(BlogFile file) {
        String prefix = ContentConstant.STORAGE_OSS.equals(file.getStorageType()) ? aliOssProperties.getKeyPrefix() : "";
        return file.getObjectKey().startsWith(prefix + FileUtils.PUBLIC_IMAGE_CATEGORY + "/");
    }

    /**
     * 打开文件流描述，不把文件内容整包读入堆内存；文件缺失、超限或大小变化时返回 503。
     *
     * @param file 数据库中的文件元数据
     * @param displayName 对外响应展示的文件名
     * @return 本地路径或可重复打开的远端输入流描述
     */
    public FileContent open(BlogFile file, String displayName) {
        return open(file, displayName, false);
    }

    /**
     * 读取已通过公开引用检查的音乐附件，仅允许音频跳转。
     *
     * @param file 文件资料和存储位置
     * @return 公开音乐附件的读取方式或跳转地址
     */
    public FileContent openPublicMusic(BlogFile file) {
        return open(file, file.getOriginalName(), aliOssProperties.isPublicAudioRedirect());
    }

    /** 先核对类型、大小和存储空间，再决定是否生成音频地址。 */
    private FileContent open(BlogFile file, String displayName, boolean allowAudioRedirect) {
        // 1. 按扩展名核对文件大小限制
        String key = file.getObjectKey();
        String extension = key == null ? "" : key.substring(key.lastIndexOf('.') + 1);
        int limit = FileUtils.maxBytes(extension);
        if (file.getSizeBytes() == null || file.getSizeBytes().signum() < 0
                || file.getSizeBytes().compareTo(BigInteger.valueOf(limit)) > 0
                || !file.getMimeType().equals(FileUtils.mimeType(extension))) {
            throw unavailable();
        }
        long sizeBytes = file.getSizeBytes().longValueExact();
        // 2. 为远端对象准备读取方式和可选跳转地址
        if (ContentConstant.STORAGE_OSS.equals(file.getStorageType())) {
            AliOssClient client = ossClient(file);
            String redirectUrl = null;
            if (allowAudioRedirect && file.getMimeType().startsWith("audio/")) {
                redirectUrl = client.publicReadUrl(key, Duration.ofMinutes(15));
            }
            return FileContent.builder()
                    .redirectUrl(redirectUrl)
                    .name(displayName)
                    .mimeType(file.getMimeType())
                    .sizeBytes(sizeBytes)
                    .openStream(() -> openOss(() -> client.open(key)))
                    .openRange((start, end) -> openOss(() -> client.openRange(key, start, end)))
                    .build();
        }
        // 3. 核对本地文件后再提供读取路径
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
     * 删除存储文件，已不存在时也算成功，供数据库提交失败后的删除重试使用。
     *
     * @param file 文件资料和存储位置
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
     * 清理临时文件或回滚后残留的文件，失败时记录固定错误，不记录路径或云端响应。
     *
     * @param temporary 临时文件路径
     * @param stored 未提交的存储对象，可为空
     */
    public void cleanup(Path temporary, BlogFile stored) {
        // 1. 补偿删除已经写入的对象
        try {
            if (stored != null && stored.getObjectKey() != null) {
                delete(stored);
            }
        } catch (RuntimeException exception) {
            log.warn("上传补偿删除失败，文件id={}", stored == null ? null : stored.getFileId());
        }
        // 2. 补偿失败也要继续清理临时文件
        try {
            if (temporary != null) {
                Files.deleteIfExists(temporary);
            }
        } catch (IOException exception) {
            logFailure("清理上传临时文件", null, exception);
        }
    }

    /** 打开已引用的对象，存储端缺失或拒绝读取时统一返回文件不可用。 */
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
     * 获取 OSS 客户端，检查文件记录中的 Bucket，不能访问其他存储空间。
     */
    private AliOssClient ossClient(BlogFile file) {
        AliOssClient client = oss.getIfAvailable();
        if (client == null || !aliOssProperties.getBucket().equals(file.getBucket())) {
            throw unavailable();
        }
        return client;
    }

    /**
     * 获取本地文件路径，文件存在时检查真实路径，不存在时检查父目录，防止访问根目录之外。
     */
    private Path localTarget(BlogFile file) throws IOException {
        // 1. 检查存储类型和对象键
        if (!ContentConstant.STORAGE_LOCAL.equals(file.getStorageType()) || !"".equals(file.getBucket())
                || file.getObjectKey() == null
                || !FileUtils.validObjectKey(file.getObjectKey())) {
            throw unavailable();
        }
        // 2. 解析目标路径并检查现有上级目录
        Path root = fileProperties.getLocalRoot().toRealPath();
        Path target = root.resolve(file.getObjectKey()).normalize();
        Path parent = target.getParent();
        // 分组目录尚未创建或已被清走时，仍先检查已有上级，保证上传和重试删除不越界。
        while (!Files.exists(parent, LinkOption.NOFOLLOW_LINKS)) {
            parent = parent.getParent();
        }
        if (!target.startsWith(root) || !parent.toRealPath().startsWith(root)
                || Files.isSymbolicLink(target)
                || (Files.exists(target, LinkOption.NOFOLLOW_LINKS)
                && (!target.toRealPath().startsWith(root) || !Files.isRegularFile(target)))) {
            throw unavailable();
        }
        return target;
    }

    /**
     * 返回文件存储不可用错误，文件缺失时也不能返回空内容充当成功。
     */
    private BusinessException unavailable() {
        return new BusinessException(HttpStatus.SERVICE_UNAVAILABLE.value(), ErrorCodeConstant.SERVICE_UNAVAILABLE, MessageConstant.REFERENCED_FILE_STORAGE_UNAVAILABLE);
    }

    /** 记录本地存储故障，保留原异常供服务内部排查。 */
    private BusinessException unavailable(String action, Long fileId, IOException cause) {
        logFailure(action, fileId, cause);
        BusinessException failure = unavailable();
        failure.initCause(cause);
        return failure;
    }

    /** 记录故障位置，避开可能包含磁盘路径的异常消息。 */
    private void logFailure(String action, Long fileId, IOException cause) {
        StackTraceElement[] frames = cause.getStackTrace();
        log.error("文件存储失败，操作={}，文件id={}，原因类型={}，位置={}", action, fileId,
                cause.getClass().getName(), frames.length == 0 ? null : frames[0]);
    }
}
