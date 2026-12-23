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
 * 公开文件前端控制器 - 提供博客端公开文件流式访问相关的 REST API 接口
 * 面向博客前台，提供公开文章附件、音乐曲目资源（支持 CDN 跳转）与展示图片的内联读取及断点续传支持
 */
@Slf4j
@RestController("publicFileController")
@RequiredArgsConstructor
public class FileController {

    private final IFileService fileService;

    /**
     * 读取公开文章附件内容
     * 此接口用于博客前台内联加载公开文章关联的附件资源，支持按请求字节范围进行分片传输
     *
     * @param articleId 文章主键 ID 字符串
     * @param fileId 附件文件主键 ID 字符串
     * @param request 当前 HTTP 请求对象，用于读取可选的 Range 字节范围请求头
     * @param response 当前 HTTP 响应对象，用于写入完整文件流或单个字节区间内容
     * @throws IOException 文件读取或网络输出流传输中断时抛出
     */
    @GetMapping("/blog/articles/{articleId}/files/{fileId}/content")
    public void attachment(@PathVariable String articleId, @PathVariable String fileId,
            HttpServletRequest request, HttpServletResponse response) throws IOException {
        log.info("读取公开文章附件: articleId={}, fileId={}", articleId, fileId);
        // 1. 解析文章与文件 ID 并读取公开附件内容
        FileContent content = fileService.attachment(IdUtils.parse(articleId), IdUtils.parse(fileId), false);
        // 2. 按字节范围或完整文件以内联方式写入响应流
        content.writeInline(request, response);
    }

    /**
     * 读取公开曲目附件内容
     * 此接口用于博客前台播放公开音乐曲目，GET 请求命中对象存储 CDN 时返回禁止缓存的 302 跳转，否则直接内联输出音频流
     *
     * @param fileId 音乐文件主键 ID 字符串
     * @param request 当前 HTTP 请求对象，用于判断请求方法及读取可选的 Range 字节范围
     * @param response 当前 HTTP 响应对象，用于输出 302 重定向响应头或音频文件内容
     * @throws IOException 文件读取或网络输出流传输中断时抛出
     */
    @GetMapping("/blog/music/files/{fileId}/content")
    public void music(@PathVariable String fileId,
            HttpServletRequest request, HttpServletResponse response) throws IOException {
        log.info("读取音乐附件: fileId={}", fileId);
        // 1. 解析文件 ID 并获取音乐附件内容（仅 GET 请求允许生成 CDN 重定向地址）
        FileContent content = fileService.musicAttachment(IdUtils.parse(fileId), "GET".equals(request.getMethod()));
        // 2. 若返回 CDN 跳转地址，则设置 302 响应与安全及防缓存响应头后直接返回
        if (content.getRedirectUrl() != null) {
            response.setStatus(HttpServletResponse.SC_FOUND);
            response.setHeader("Location", content.getRedirectUrl());
            response.setHeader(HttpConstant.HEADER_CACHE_CONTROL, HttpConstant.CACHE_NO_STORE);
            response.setHeader(HttpConstant.HEADER_CONTENT_TYPE_OPTIONS, HttpConstant.NOSNIFF);
            response.setHeader(HttpConstant.HEADER_REFERRER_POLICY, "strict-origin-when-cross-origin");
            return;
        }
        // 3. 否则以内联方式向客户端输出完整文件或指定字节区间
        content.writeInline(request, response);
    }

    /**
     * 读取公开展示图片内容
     * 此接口用于博客前台加载站点展示类图片资源，受访问频次限流保护并支持字节范围读取
     *
     * @param fileId 图片文件主键 ID 字符串
     * @param request 当前 HTTP 请求对象，用于读取可选的 Range 字节范围请求头
     * @param response 当前 HTTP 响应对象，用于写入完整图片或单个字节区间内容
     * @throws IOException 文件读取或网络输出流传输中断时抛出
     */
    @GetMapping("/blog/display-images/{fileId}")
    @RateLimit(value = "display-image-read", limit = 120)
    public void displayImage(@PathVariable String fileId,
            HttpServletRequest request, HttpServletResponse response) throws IOException {
        log.info("读取公开展示图片: fileId={}", fileId);
        // 1. 解析文件 ID 并加载公开展示图片内容
        FileContent content = fileService.displayImage(IdUtils.parse(fileId));
        // 2. 按字节范围或完整文件以内联方式写入响应流
        content.writeInline(request, response);
    }
}
