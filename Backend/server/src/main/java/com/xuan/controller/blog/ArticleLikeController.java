package com.xuan.controller.blog;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.xuan.annotation.RateLimit;
import com.xuan.constant.ErrorCodeConstant;
import com.xuan.constant.MessageConstant;
import com.xuan.constant.RateLimitConstant;
import com.xuan.exception.BusinessException;
import com.xuan.result.Result;
import com.xuan.service.IArticleLikeService;
import com.xuan.utils.IdUtils;
import com.xuan.vo.LikeStateVO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 文章点赞前端控制器 - 提供博客端文章点赞状态查询与点赞操作相关的 REST API 接口
 * 面向博客前台文章详情页，提供点赞状态查询、用户点赞与取消点赞功能
 */
@Slf4j
@RestController
@RequestMapping("/blog/articles/{articleId}/like")
@RequiredArgsConstructor
public class ArticleLikeController {

    private final IArticleLikeService articleLikeService;

    /**
     * 查询当前用户对文章的点赞状态
     * 此接口用于获取指定文章的当前点赞总数以及当前登录用户是否已点赞的状态信息
     *
     * @param articleId 文章主键 ID 字符串
     * @return 统一响应结果，包含点赞状态与最新点赞数 {@link LikeStateVO}
     */
    @GetMapping
    public Result<LikeStateVO> state(@PathVariable String articleId) {
        log.info("查询文章点赞状态: articleId={}", articleId);
        return Result.ok(articleLikeService.state(IdUtils.parse(articleId)));
    }

    /**
     * 为文章点赞
     * 此接口用于具备点赞权限的登录用户为指定公开文章点赞，受按用户维度的频率限制且不允许携带请求体
     *
     * @param articleId 文章主键 ID 字符串
     * @param body 原始请求体内容，必须为空，否则拒绝请求
     * @return 统一响应结果，包含点赞后的最新点赞状态与点赞数 {@link LikeStateVO}
     */
    @PutMapping
    @SaCheckPermission("blog:article:like")
    @RateLimit(value = RateLimitConstant.ARTICLE_LIKE, limit = RateLimitConstant.ARTICLE_LIKE_LIMIT,
            dimension = RateLimit.Dimension.USER)
    public Result<LikeStateVO> like(@PathVariable String articleId, @RequestBody(required = false) String body) {
        log.info("文章点赞: articleId={}", articleId);
        // 1. 校验请求体必须为空
        rejectBody(body);
        // 2. 解析文章 ID 并执行点赞
        return Result.ok(articleLikeService.like(IdUtils.parse(articleId)));
    }

    /**
     * 取消文章点赞
     * 此接口用于具备点赞权限的登录用户取消对指定文章的点赞，受按用户维度的频率限制且不允许携带请求体
     *
     * @param articleId 文章主键 ID 字符串
     * @param body 原始请求体内容，必须为空，否则拒绝请求
     * @return 统一响应结果，包含取消点赞后的最新点赞状态与点赞数 {@link LikeStateVO}
     */
    @DeleteMapping
    @SaCheckPermission("blog:article:like")
    @RateLimit(value = RateLimitConstant.ARTICLE_LIKE, limit = RateLimitConstant.ARTICLE_LIKE_LIMIT,
            dimension = RateLimit.Dimension.USER)
    public Result<LikeStateVO> unlike(@PathVariable String articleId, @RequestBody(required = false) String body) {
        log.info("取消文章点赞: articleId={}", articleId);
        // 1. 校验请求体必须为空
        rejectBody(body);
        // 2. 解析文章 ID 并取消点赞
        return Result.ok(articleLikeService.unlike(IdUtils.parse(articleId)));
    }

    /**
     * 拒绝非空请求体
     * 此辅助方法用于拦截无载荷接口中意外传入的请求体，若不为空则抛出 400 参数校验异常
     *
     * @param body 原始请求体字符串，期望为 null
     */
    private void rejectBody(String body) {
        if (body != null) {
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCodeConstant.VALIDATION_ERROR, MessageConstant.BODY_NOT_ALLOWED);
        }
    }
}
