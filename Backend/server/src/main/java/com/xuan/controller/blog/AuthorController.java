package com.xuan.controller.blog;

import com.xuan.dto.PageQueryDTO;
import com.xuan.result.PageResult;
import com.xuan.result.Result;
import com.xuan.service.IArticleService;
import com.xuan.utils.IdUtils;
import com.xuan.vo.AuthorPublicVO;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 作者前端控制器 - 提供博客端公开文章作者资料查询相关的 REST API 接口
 * 面向博客前台，提供已发布文章作者的分页列表浏览及单个作者公开资料查看功能
 */
@Slf4j
@RestController
@RequestMapping("/blog/authors")
@RequiredArgsConstructor
public class AuthorController {

    private final IArticleService articleService;

    /**
     * 分页查询公开文章作者列表
     * 此接口用于博客前台分页获取拥有公开文章的作者列表及其公开统计信息
     *
     * @param query 分页查询参数对象，包含页码与每页条数
     * @return 统一响应结果，包含公开作者分页数据 {@link PageResult}（元素为 {@link AuthorPublicVO}）
     */
    @GetMapping
    public Result<PageResult<AuthorPublicVO>> list(@Valid @ModelAttribute PageQueryDTO query) {
        log.info("分页查询公开文章作者列表");
        return Result.ok(articleService.publicAuthors(query));
    }

    /**
     * 根据 ID 查询公开作者资料
     * 此接口用于博客前台查看指定作者的对外公开个人资料与创作概况
     *
     * @param userId 作者用户主键 ID 字符串
     * @return 统一响应结果，包含作者公开资料视图 {@link AuthorPublicVO}
     */
    @GetMapping("/{userId}")
    public Result<AuthorPublicVO> detail(@PathVariable String userId) {
        log.info("根据 ID 查询公开作者资料: userId={}", userId);
        return Result.ok(articleService.publicAuthor(IdUtils.parse(userId)));
    }
}
