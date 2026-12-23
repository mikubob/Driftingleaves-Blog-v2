package com.xuan.controller.blog;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.xuan.annotation.RateLimit;
import com.xuan.dto.CommentCreateDTO;
import com.xuan.dto.DiscussionPublicQueryDTO;
import com.xuan.result.PageResult;
import com.xuan.result.Result;
import com.xuan.service.ICommentService;
import com.xuan.utils.IdUtils;
import com.xuan.vo.CommentOwnVO;
import com.xuan.vo.CommentPublicVO;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 文章评论前端控制器 - 提供博客端文章评论查询与发表相关的 REST API 接口
 * 面向博客前台文章详情页，提供公开评论分页浏览及带验证码校验的用户发表评论能力
 */
@Slf4j
@RestController("publicCommentController")
@RequestMapping("/blog/articles/{articleId}/comments")
@RequiredArgsConstructor
public class CommentController {

    private final ICommentService commentService;

    /**
     * 分页查询文章公开评论
     * 此接口用于博客前台文章详情页分页加载指定文章下已通过审核的公开评论及回复列表
     *
     * @param articleId 文章主键 ID 字符串
     * @param query 讨论查询参数对象，包含分页信息与排序筛选条件
     * @return 统一响应结果，包含公开评论分页数据 {@link PageResult}（元素为 {@link CommentPublicVO}）
     */
    @GetMapping
    public Result<PageResult<CommentPublicVO>> list(@PathVariable String articleId,
            @Valid @ModelAttribute DiscussionPublicQueryDTO query) {
        log.info("分页查询文章公开评论: articleId={}", articleId);
        return Result.ok(commentService.publicComments(IdUtils.parse(articleId), query));
    }

    /**
     * 发表文章评论
     * 此接口用于具备评论权限的登录用户在指定文章下发表新评论或回复，需通过算术验证码与用户限流校验
     *
     * @param articleId 文章主键 ID 字符串
     * @param body 评论创建参数对象，包含评论正文、父评论 ID 及算术验证码信息
     * @param request 当前 HTTP 请求对象，用于记录客户端 IP 与浏览器环境
     * @return HTTP 201 响应，包含新建评论的本人视角详情 {@link CommentOwnVO}
     */
    @PostMapping
    @SaCheckPermission("blog:comment:create")
    @RateLimit(value = "comment:create", limit = 10, dimension = RateLimit.Dimension.USER)
    public ResponseEntity<Result<CommentOwnVO>> create(@PathVariable String articleId,
            @Valid @RequestBody CommentCreateDTO body,
            HttpServletRequest request) {
        log.info("发表文章评论: articleId={}", articleId);
        // 1. 校验算术验证码并创建文章评论
        CommentOwnVO comment = commentService.createWithCaptcha(IdUtils.parse(articleId), body, request);
        // 2. 返回 201 创建响应及新建评论数据
        return ResponseEntity.status(201).body(Result.ok(comment));
    }
}
