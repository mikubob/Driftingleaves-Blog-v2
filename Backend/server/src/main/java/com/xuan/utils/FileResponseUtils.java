package com.xuan.utils;

import com.xuan.constant.HttpConstants;
import com.xuan.model.FileContent;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.io.FileSystemResource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;

import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 写出已授权的完整文件或单个字节区间。 */
public final class FileResponseUtils {

    private static final Pattern SINGLE_RANGE = Pattern.compile("bytes=([0-9]*)-([0-9]*)", Pattern.CASE_INSENSITIVE);

    private FileResponseUtils() {
    }

    /** 写出内联文件，在设置成功响应头前打开存储流，便于统一处理存储错误。 */
    public static void inline(FileContent file, HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        // 1. 解析字节区间，HEAD 请求忽略区间，越界时返回 416
        long size = file.getSizeBytes();
        boolean head = "HEAD".equals(request.getMethod());
        ByteRange range = head ? null : parseRange(request.getHeader(HttpHeaders.RANGE), size);
        if (range != null && range.start() >= size) {
            setHeaders(file, response);
            response.setStatus(HttpServletResponse.SC_REQUESTED_RANGE_NOT_SATISFIABLE);
            response.setHeader(HttpHeaders.CONTENT_RANGE, "bytes */" + size);
            response.setContentLengthLong(0);
            return;
        }

        // 2. 优先按区间打开，否则跳过前置字节
        boolean nativeRange = range != null && file.getLocalPath() == null && file.getOpenRange() != null;
        try (InputStream input = nativeRange ? file.getOpenRange().apply(range.start(), range.end()) : open(file)) {
            if (range != null && !nativeRange) {
                input.skipNBytes(range.start());
            }
            // 3. 定位成功后再写入状态和响应头
            setHeaders(file, response);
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
    private static InputStream open(FileContent file) throws IOException {
        if (file.getLocalPath() != null) {
            return new FileSystemResource(file.getLocalPath()).getInputStream();
        }
        return file.getOpenStream().get();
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
    private static void setHeaders(FileContent file, HttpServletResponse response) {
        // 1. 为文本指定字符集，构造内联文件名
        MediaType type = MediaType.parseMediaType(file.getMimeType());
        if ("text".equalsIgnoreCase(type.getType())) {
            type = new MediaType(type, StandardCharsets.UTF_8);
        }
        String disposition = ContentDisposition.inline()
                .filename(file.getName(), StandardCharsets.UTF_8)
                .build()
                .toString();
        // 2. 声明区间支持并限制缓存和类型嗅探
        response.setContentType(type.toString());
        response.setHeader(HttpHeaders.ACCEPT_RANGES, "bytes");
        response.setHeader(HttpConstants.HEADER_CACHE_CONTROL, HttpConstants.CACHE_NO_STORE);
        response.setHeader(HttpConstants.HEADER_CONTENT_TYPE_OPTIONS, HttpConstants.NOSNIFF);
        response.setHeader(HttpConstants.HEADER_CONTENT_DISPOSITION, disposition);
    }

    /** 保存包含首尾字节的区间。 */
    private record ByteRange(long start, long end) {
    }
}
