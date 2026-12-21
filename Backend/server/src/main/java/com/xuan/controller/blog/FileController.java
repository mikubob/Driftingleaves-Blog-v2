package com.xuan.controller.blog;

import com.xuan.annotation.RateLimit;
import com.xuan.constant.HttpConstant;
import com.xuan.handler.FileContent;
import com.xuan.service.IFileService;
import com.xuan.utils.IdUtils;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;

/**
 * 博客端公开文件接口
 */
@Slf4j
@RestController("publicFileController")
@RequiredArgsConstructor
public class FileController {

    private final IFileService fileService;

    /**
     * 读取公开文章附件内容
     *
     * @param articleId 文章 ID
     * @param fileId 文件 ID
     * @param request 读取可选的字节范围
     * @param response 写入完整文件或单个区间
     * @throws IOException 传输中断
     */
    @GetMapping("/blog/articles/{articleId}/files/{fileId}/content")
    public void attachment(@PathVariable String articleId, @PathVariable String fileId,
            HttpServletRequest request, HttpServletResponse response) throws IOException {
        log.info("读取公开文章附件: articleId={}, fileId={}", articleId, fileId);
        FileContent content = fileService.attachment(IdUtils.parse(articleId), IdUtils.parse(fileId), false);
        content.writeInline(request, response);
    }

    /**
     * 读取公开曲目附件，GET 可跳转至 CDN，禁止缓存跳转响应。
     *
     * @param fileId 文件 ID
     * @param request 读取可选的字节范围
     * @param response 写入完整文件或单个区间
     * @throws IOException 传输中断
     */
    @GetMapping("/blog/music/files/{fileId}/content")
    public void music(@PathVariable String fileId,
            HttpServletRequest request, HttpServletResponse response) throws IOException {
        log.info("读取音乐附件: fileId={}", fileId);
        FileContent content = fileService.musicAttachment(IdUtils.parse(fileId), "GET".equals(request.getMethod()));
        if (content.getRedirectUrl() != null) {
            response.setStatus(HttpServletResponse.SC_FOUND);
            response.setHeader("Location", content.getRedirectUrl());
            response.setHeader(HttpConstant.HEADER_CACHE_CONTROL, HttpConstant.CACHE_NO_STORE);
            response.setHeader(HttpConstant.HEADER_CONTENT_TYPE_OPTIONS, HttpConstant.NOSNIFF);
            response.setHeader(HttpConstant.HEADER_REFERRER_POLICY, "strict-origin-when-cross-origin");
            return;
        }
        content.writeInline(request, response);
    }

    /**
     * 读取公开展示图片内容
     *
     * @param fileId 文件 ID
     * @param request 读取可选的字节范围
     * @param response 写入完整文件或单个区间
     * @throws IOException 传输中断
     */
    @GetMapping("/blog/display-images/{fileId}")
    @RateLimit(value = "display-image-read", limit = 120)
    public void displayImage(@PathVariable String fileId,
            HttpServletRequest request, HttpServletResponse response) throws IOException {
        log.info("读取公开展示图片: fileId={}", fileId);
        FileContent content = fileService.displayImage(IdUtils.parse(fileId));
        content.writeInline(request, response);
    }
}
