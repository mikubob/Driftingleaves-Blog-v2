package com.xuan.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.ToString;

import java.io.InputStream;
import java.nio.file.Path;
import java.util.function.BiFunction;
import java.util.function.Supplier;

/**
 * 描述已授权的文件，按类型限长（最多128MiB），本地走文件路径、OSS走输入流，避免整包入堆。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class FileContent {

    // 文件名
    private String name;

    // MIME类型
    private String mimeType;

    // 文件字节大小
    private long sizeBytes;

    // 本地文件路径（本地存储时非空）
    private Path localPath;

    // 每次读取远端对象时打开新流，由响应写出阶段负责关闭。
    private Supplier<InputStream> openStream;

    /** 打开远端文件指定区间，起止位置均包含在内。 */
    private BiFunction<Long, Long, InputStream> openRange;

    /** 仅供公开音乐 GET 请求跳转，避免日志记录签名。 */
    @ToString.Exclude
    private String redirectUrl;

    /**
     * 创建只提供完整流的文件描述。
     *
     * @param name 文件名
     * @param mimeType 文件媒体类型
     * @param sizeBytes 文件大小（字节）
     * @param localPath 本地存储路径
     * @param openStream 远端文件流的创建方法
     */
    public FileContent(String name, String mimeType, long sizeBytes, Path localPath, Supplier<InputStream> openStream) {
        this(name, mimeType, sizeBytes, localPath, openStream, null, null);
    }
}
