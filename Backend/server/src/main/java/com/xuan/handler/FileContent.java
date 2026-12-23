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

/**
 * 已授权文件内容写出器 - 封装本地或远端存储文件的流式内联输出与 HTTP Range 断点续传
 * 支持单区间字节读取（206 Partial Content）与 HEAD 探测，本地文件直读路径、OSS 文件按需打开输入流，避免将最大 128MiB 的文件内容整包加载进 JVM 堆内存。
 */
@Getter
@Builder
@AllArgsConstructor
public class FileContent {

    /**
     * 单字节区间 Range 请求头解析正则（如 {@code bytes=0-1023}）
     */
    private static final Pattern SINGLE_RANGE = Pattern.compile("bytes=([0-9]*)-([0-9]*)", Pattern.CASE_INSENSITIVE);

    /**
     * 对外展示与下载使用的原始文件名
     */
    private final String name;

    /**
     * 文件 MIME 媒体类型
     */
    private final String mimeType;

    /**
     * 文件总字节大小
     */
    private final long sizeBytes;

    /**
     * 本地磁盘文件路径（本地存储模式非空，远端 OSS 模式为 null）
     */
    private final Path localPath;

    /**
     * 远端对象完整输入流打开工厂（每次读取新开流，由响应写出阶段自动关闭）
     */
    private final Supplier<InputStream> openStream;

    /**
     * 远端对象按字节区间打开工厂（起止偏移量均包含在内）
     */
    private final BiFunction<Long, Long, InputStream> openRange;

    /**
     * 仅供公开音乐 GET 请求使用的短时跳转地址（避免在日志中记录真实访问链接）
     */
    private final String redirectUrl;

    /**
     * 构造仅提供完整输入流读取的文件内容描述对象
     *
     * @param name 文件名
     * @param mimeType 文件 MIME 类型
     * @param sizeBytes 文件总字节数
     * @param localPath 本地存储路径（远端存储传 null）
     * @param openStream 远端完整输入流提供器
     */
    public FileContent(String name, String mimeType, long sizeBytes, Path localPath, Supplier<InputStream> openStream) {
        this(name, mimeType, sizeBytes, localPath, openStream, null, null);
    }

    /**
     * 将文件内容以内联方式流式写出到 HTTP 响应
     * 严格先打开底层存储流并完成偏移定位，再写入 200/206 成功响应头，确保存储异常仍可交由全局异常处理器返回 JSON 错误。
     *
     * @param request 当前 HTTP 请求（用于识别 HEAD 方法与 Range 请求头）
     * @param response 当前 HTTP 响应
     * @throws IOException 读取存储流或写出响应输出流失败时抛出
     */
    public void writeInline(HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        // 1. 解析 Range 字节区间（HEAD 请求忽略区间）；起始偏移越界时返回 416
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

        // 2. 优先使用远端原生区间流，本地文件或不支持区间拉取时打开完整流并跳过前置字节
        boolean nativeRange = range != null && localPath == null && openRange != null;
        try (InputStream input = nativeRange ? openRange.apply(range.start(), range.end()) : open()) {
            if (range != null && !nativeRange) {
                input.skipNBytes(range.start());
            }

            // 3. 流定位成功后再写入安全响应头、状态码与精确响应长度
            setHeaders(response);
            long length = size;
            if (range != null) {
                length = range.end() - range.start() + 1;
                response.setStatus(HttpServletResponse.SC_PARTIAL_CONTENT);
                response.setHeader(HttpHeaders.CONTENT_RANGE, "bytes " + range.start() + "-" + range.end() + "/" + size);
            }
            response.setContentLengthLong(length);

            // 4. 非 HEAD 请求按约定长度流式拷贝正文至客户端
            if (!head && length > 0) {
                copy(input, response.getOutputStream(), length);
            }
        }
    }

    /**
     * 解析单区间 HTTP Range 请求头为闭区间字节范围
     * 格式错误或多区间请求忽略 Range 返回完整文件；返回的起始位置等于文件总大小表示无可读取字节（需响应 416）。
     *
     * @param header HTTP Range 请求头原值
     * @param size 文件总字节大小
     * @return 解析后的字节闭区间；不需要或不合法的区间返回 null
     */
    private static ByteRange parseRange(String header, long size) {
        // 1. 仅支持标准的单区间 bytes=start-end 格式
        if (header == null) {
            return null;
        }
        Matcher matcher = SINGLE_RANGE.matcher(header.trim());
        if (!matcher.matches()) {
            return null;
        }

        // 2. 省略起点（bytes=-suffix）时从文件末尾倒推后缀字节区间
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

        // 3. 过滤起止倒置的非法区间，并按文件实际大小截断上下界（兼容超大数字不溢出）
        BigInteger start = new BigInteger(first);
        BigInteger end = last.isEmpty() ? total : new BigInteger(last);
        if (!last.isEmpty() && end.compareTo(start) < 0) {
            return null;
        }
        return new ByteRange(start.min(total).longValueExact(), Math.min(end.min(total).longValueExact(), size - 1));
    }

    /**
     * 打开本地文件输入流或远端存储完整输入流
     *
     * @return 可读取文件字节的输入流（调用方负责关闭）
     * @throws IOException 打开本地文件失败时抛出
     */
    public InputStream open() throws IOException {
        if (localPath != null) {
            return Files.newInputStream(localPath);
        }
        return openStream.get();
    }

    /**
     * 从输入流精确拷贝指定字节数到输出流
     * 限定写出上限，防止本地文件区间读取超出末尾后继续发送多余字节。
     *
     * @param input 源输入流
     * @param output 目标输出流
     * @param remaining 需要精确拷贝的字节数
     * @throws IOException 读取提前结束或传输发生 IO 异常时抛出
     */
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

    /**
     * 设置文件内联展示所需的内容类型、文件名与安全防护响应头
     *
     * @param response 当前 HTTP 响应
     */
    private void setHeaders(HttpServletResponse response) {
        // 1. 为文本类媒体补充 UTF-8 字符集，并构造 UTF-8 编码的内联文件名头
        MediaType type = MediaType.parseMediaType(mimeType);
        if ("text".equalsIgnoreCase(type.getType())) {
            type = new MediaType(type, StandardCharsets.UTF_8);
        }
        String disposition = ContentDisposition.inline()
                .filename(name, StandardCharsets.UTF_8)
                .build()
                .toString();

        // 2. 声明支持字节区间请求，并设置禁用缓存与禁止浏览器 MIME 嗅探头
        response.setContentType(type.toString());
        response.setHeader(HttpHeaders.ACCEPT_RANGES, "bytes");
        response.setHeader(HttpConstant.HEADER_CACHE_CONTROL, HttpConstant.CACHE_NO_STORE);
        response.setHeader(HttpConstant.HEADER_CONTENT_TYPE_OPTIONS, HttpConstant.NOSNIFF);
        response.setHeader(HttpConstant.HEADER_CONTENT_DISPOSITION, disposition);
    }

    /**
     * 字节闭区间记录 - 封装包含首尾位置的字节范围
     *
     * @param start 起始字节偏移（含）
     * @param end 结束字节偏移（含）
     */
    private record ByteRange(long start, long end) {
    }
}
