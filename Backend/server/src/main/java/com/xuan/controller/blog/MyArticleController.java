package com.xuan.controller.blog;

import com.xuan.dto.PageQueryDTO;
import com.xuan.result.PageResult;
import com.xuan.result.Result;
import com.xuan.service.IArticleService;
import com.xuan.vo.LikedArticleVO;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 本人点赞文章前端控制器 - 提供当前登录用户点赞文章查询相关的 REST API 接口
 * 面向博客前台个人中心，提供当前用户点赞过的公开文章分页列表查询功能
 */
@Slf4j
@RestController("ownArticleController")
@RequestMapping("/blog/me/liked-articles")
@RequiredArgsConstructor
public class MyArticleController {

    private final IArticleService articleService;

    /**
     * 分页查询本人点赞的公开文章
     * 此接口用于博客前台个人中心按分页获取当前登录用户已点赞且处于公开状态的文章列表
     *
     * @param query 分页查询参数对象，包含页码与每页条数
     * @return 统一响应结果，包含本人点赞文章分页数据 {@link PageResult}（元素为 {@link LikedArticleVO}）
     */
    @GetMapping
    public Result<PageResult<LikedArticleVO>> list(@Valid @ModelAttribute PageQueryDTO query) {
        log.info("分页查询本人点赞文章列表");
        return Result.ok(articleService.likedArticles(query));
    }
}
