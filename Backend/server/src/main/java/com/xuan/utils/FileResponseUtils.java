package com.xuan.utils;

import com.xuan.constant.HttpConstants;
import com.xuan.model.FileContent;
import org.springframework.core.io.AbstractResource;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/**
 * 文件响应构建工具，生成安全的内联流式文件响应并交由 Spring MVC 写出与关闭流。
 */
public final class FileResponseUtils {

    private FileResponseUtils() {
    }

    /**
     * 构建内联文件响应，设置安全文件名、内容类型及防嗅探响应头，文本类型补齐 UTF-8 编码。
     *
     * @param file 已校验权限的流式文件描述
     * @return 带安全响应头的流式资源响应
     */
    public static ResponseEntity<Resource> inline(FileContent file) {
        MediaType type = MediaType.parseMediaType(file.getMimeType());
        if (file.getMimeType().startsWith("text/")) {
            type = new MediaType(type, StandardCharsets.UTF_8);
        }

        String disposition = ContentDisposition.inline()
                .filename(file.getName(), StandardCharsets.UTF_8)
                .build()
                .toString();
        Resource resource = file.getLocalPath() != null
                ? new FileSystemResource(file.getLocalPath()) : new RemoteFileResource(file);
        return ResponseEntity.ok()
                .contentType(type)
                .contentLength(file.getSizeBytes())
                .header(HttpConstants.HEADER_CACHE_CONTROL, HttpConstants.CACHE_NO_STORE)
                .header(HttpConstants.HEADER_CONTENT_TYPE_OPTIONS, HttpConstants.NOSNIFF)
                .header(HttpConstants.HEADER_CONTENT_DISPOSITION, disposition)
                .body(resource);
    }

    /**
     * 按需打开 OSS 流，支持 Spring MVC 在多区间读取时重新打开同一个对象。
     */
    private static final class RemoteFileResource extends AbstractResource {
        private final FileContent file;

        private RemoteFileResource(FileContent file) {
            this.file = file;
        }

        /** 打开新流，由 Spring MVC 关闭。 */
        @Override
        public InputStream getInputStream() {
            return file.getOpenStream().get();
        }

        /** 返回已校验的长度，避免读流估算。 */
        @Override
        public long contentLength() {
            return file.getSizeBytes();
        }

        /** 返回对外展示的文件名。 */
        @Override
        public String getFilename() {
            return file.getName();
        }

        /** 返回用于诊断的资源类型。 */
        @Override
        public String getDescription() {
            return "OSS 文件响应";
        }
    }
}
