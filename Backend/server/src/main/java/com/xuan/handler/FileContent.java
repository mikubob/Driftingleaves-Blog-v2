package com.xuan.handler;

import com.xuan.constant.HttpConstant;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;

import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.BiFunction;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 描述已授权的文件，按类型限长（最多128MiB），本地走文件路径、OSS走输入流，避免整包入堆。 */
@Getter
@Builder
@AllArgsConstructor
public class FileContent {

    private static final Pattern SINGLE_RANGE = Pattern.compile("bytes=([0-9]*)-([0-9]*)", Pattern.CASE_INSENSITIVE);

    // 文件名
    private final String name;

    // MIME类型
    private final String mimeType;

    // 文件字节大小
    private final long sizeBytes;

    // 本地文件路径（本地存储时非空）
    private final Path localPath;

    // 每次读取远端对象时打开新流，由响应写出阶段负责关闭。
    private final Supplier<InputStream> openStream;

    /** 打开远端文件指定区间，起止位置均包含在内。 */
    private final BiFunction<Long, Long, InputStream> openRange;

    /** 仅供公开音乐 GET 请求跳转，避免日志记录访问地址。 */
    private final String redirectUrl;

    /** 创建只提供完整流的文件描述。 */
    public FileContent(String name, String mimeType, long sizeBytes, Path localPath, Supplier<InputStream> openStream) {
        this(name, mimeType, sizeBytes, localPath, openStream, null, null);
    }

    /** 写出内联文件，在设置成功响应头前打开存储流，便于统一处理存储错误。 */
    public void writeInline(HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        // 1. 解析字节区间，HEAD 请求忽略区间，越界时返回 416
        long size = sizeBytes;
        boolean head = "HEAD".equals(request.getMethod());
        ByteRange range = head ? null : parseRange(request.getHeader(HttpHeaders.RANGE), size);
        if (range != null && range.start() >= size) {
            setHeaders(response);
            response.setStatus(HttpServletResponse.SC_REQUESTED_RANGE_NOT_SATISFIABLE);
            response.setHeader(HttpHeaders.CONTENT_RANGE, "bytes */" + size);
            response.setContentLengthLong(0);
            return;
        }

        // 2. 优先按区间打开，否则跳过前置字节
        boolean nativeRange = range != null && localPath == null && openRange != null;
        try (InputStream input = nativeRange ? openRange.apply(range.start(), range.end()) : open()) {
            if (range != null && !nativeRange) {
                input.skipNBytes(range.start());
            }
            // 3. 定位成功后再写入状态和响应头
            setHeaders(response);
            long length = size;
            if (range != null) {
                length = range.end() - range.start() + 1;
                response.setStatus(HttpServletResponse.SC_PARTIAL_CONTENT);
                response.setHeader(HttpHeaders.CONTENT_RANGE, "bytes " + range.start() + "-" + range.end() + "/" + size);
            }
            response.setContentLengthLong(length);
            // 4. 仅发送约定长度的正文
            if (!head && length > 0) {
                copy(input, response.getOutputStream(), length);
            }
        }
    }

    /** 解析闭区间，格式错误或多区间时返回完整文件，起点等于文件长度表示没有可读字节。 */
    private static ByteRange parseRange(String header, long size) {
        // 1. 只接受单个字节区间
        if (header == null) {
            return null;
        }
        Matcher matcher = SINGLE_RANGE.matcher(header.trim());
        if (!matcher.matches()) {
            return null;
        }
        // 2. 省略起点时从文件末尾倒推
        String first = matcher.group(1);
        String last = matcher.group(2);
        BigInteger total = BigInteger.valueOf(size);
        if (first.isEmpty()) {
            if (last.isEmpty()) {
                return null;
            }
            long suffix = new BigInteger(last).min(total).longValueExact();
            return new ByteRange(size - suffix, size - 1);
        }

        // 3. 排除倒置区间并按文件大小截断
        BigInteger start = new BigInteger(first);
        BigInteger end = last.isEmpty() ? total : new BigInteger(last);
        if (!last.isEmpty() && end.compareTo(start) < 0) {
            return null;
        }
        return new ByteRange(start.min(total).longValueExact(), Math.min(end.min(total).longValueExact(), size - 1));
    }

    /** 打开本地文件或远端完整流。 */
    public InputStream open() throws IOException {
        if (localPath != null) {
            return Files.newInputStream(localPath);
        }
        return openStream.get();
    }

    /** 限定写出长度，防止本地文件读到区间末尾后继续发送。 */
    private static void copy(InputStream input, OutputStream output, long remaining) throws IOException {
        byte[] buffer = new byte[65536];
        while (remaining > 0) {
            int count = input.read(buffer, 0, (int) Math.min(buffer.length, remaining));
            if (count < 0) {
                throw new EOFException("文件内容短于指定范围");
            }
            output.write(buffer, 0, count);
            remaining -= count;
        }
    }

    /** 设置文件名、类型和缓存限制。 */
    private void setHeaders(HttpServletResponse response) {
        // 1. 为文本指定字符集，构造内联文件名
        MediaType type = MediaType.parseMediaType(mimeType);
        if ("text".equalsIgnoreCase(type.getType())) {
            type = new MediaType(type, StandardCharsets.UTF_8);
        }
        String disposition = ContentDisposition.inline()
                .filename(name, StandardCharsets.UTF_8)
                .build()
                .toString();
        // 2. 声明区间支持并限制缓存和类型嗅探
        response.setContentType(type.toString());
        response.setHeader(HttpHeaders.ACCEPT_RANGES, "bytes");
        response.setHeader(HttpConstant.HEADER_CACHE_CONTROL, HttpConstant.CACHE_NO_STORE);
        response.setHeader(HttpConstant.HEADER_CONTENT_TYPE_OPTIONS, HttpConstant.NOSNIFF);
        response.setHeader(HttpConstant.HEADER_CONTENT_DISPOSITION, disposition);
    }

    /** 保存包含首尾字节的区间。 */
    private record ByteRange(long start, long end) {
    }
}
