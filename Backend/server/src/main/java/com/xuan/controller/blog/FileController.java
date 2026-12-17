package com.xuan.controller.blog;

import com.xuan.annotation.RateLimit;
import com.xuan.constant.HttpConstants;
import com.xuan.model.FileContent;
import com.xuan.service.IFileService;
import com.xuan.utils.FileResponseUtils;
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
        FileResponseUtils.inline(content, request, response);
    }

    /**
     * 读取公开曲目附件，GET 可跳转至音频地址，禁止缓存跳转响应。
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
            response.setHeader(HttpConstants.HEADER_CACHE_CONTROL, HttpConstants.CACHE_NO_STORE);
            response.setHeader(HttpConstants.HEADER_CONTENT_TYPE_OPTIONS, HttpConstants.NOSNIFF);
            // 覆盖过滤器默认策略，固定 CDN 地址需要来源，签名地址继续隐藏来源。
            String policy = content.getRedirectUrl().contains("?")
                    ? HttpConstants.REFERRER_NO_REFERRER : "strict-origin-when-cross-origin";
            response.setHeader(HttpConstants.HEADER_REFERRER_POLICY, policy);
            return;
        }
        FileResponseUtils.inline(content, request, response);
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
        FileResponseUtils.inline(content, request, response);
    }
}
