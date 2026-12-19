package com.xuan.controller.admin;

import java.net.URI;
import cn.dev33.satoken.annotation.SaCheckPermission;
import com.xuan.dto.AdminArticleQueryDTO;
import com.xuan.dto.ArticleWriteDTO;
import com.xuan.dto.BatchIdsDTO;
import com.xuan.dto.BatchStatusDTO;
import com.xuan.result.PageResult;
import com.xuan.result.Result;
import com.xuan.service.IArticleService;
import com.xuan.utils.IdUtils;
import com.xuan.vo.ArticleAdminDetailVO;
import com.xuan.vo.ArticleAdminVO;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 管理端文章接口
 */
@Slf4j
@RestController
@RequestMapping("/admin/articles")
@RequiredArgsConstructor
public class ArticleController {

    private final IArticleService articleService;

    /**
     * 分页条件查询后台文章列表
     *
     * @param query 查询参数
     * @return 后台文章分页结果
     */
    @GetMapping
    @SaCheckPermission("blog:article:query")
    public Result<PageResult<ArticleAdminVO>> list(@Valid @ModelAttribute AdminArticleQueryDTO query) {
        log.info("分页查询后台文章列表");
        PageResult<ArticleAdminVO> pageResult = articleService.adminArticles(query);
        return Result.ok(pageResult);
    }

    /**
     * 根据 ID 查询文章详情
     *
     * @param articleId 文章 ID
     * @return 文章详情
     */
    @GetMapping("/{articleId}")
    @SaCheckPermission("blog:article:query")
    public Result<ArticleAdminDetailVO> detail(@PathVariable String articleId) {
        log.info("根据 ID 查询后台文章详情: articleId={}", articleId);
        return Result.ok(articleService.detail(IdUtils.parse(articleId)));
    }

    /**
     * 创建文章草稿
     *
     * @param body 文章写入参数
     * @return 201 响应及 Location 响应头
     */
    @PostMapping
    @SaCheckPermission("blog:article:create")
    public ResponseEntity<Result<ArticleAdminDetailVO>> create(@Valid @RequestBody ArticleWriteDTO body) {
        log.info("创建文章草稿");
        ArticleAdminDetailVO result = articleService.create(body);
        String location = "/api/v1/admin/articles/" + result.getArticleId();
        return ResponseEntity.created(URI.create(location)).body(Result.ok(result));
    }

    /**
     * 根据 ID 更新文章
     *
     * @param articleId 文章 ID
     * @param body 完整文章内容参数
     * @return 更新后的文章详情
     */
    @PutMapping("/{articleId}")
    @SaCheckPermission("blog:article:update")
    public Result<ArticleAdminDetailVO> update(@PathVariable String articleId,
            @Validated(ArticleWriteDTO.Replace.class) @RequestBody ArticleWriteDTO body) {
        log.info("更新文章: articleId={}", articleId);
        return Result.ok(articleService.update(IdUtils.parse(articleId), body));
    }

    /**
     * 批量发布或下架文章
     *
     * @param body 批量状态变更参数
     * @return 操作结果，数据为空
     */
    @PutMapping("/batch-status")
    @SaCheckPermission("blog:article:publish")
    public Result<Void> status(@Valid @RequestBody BatchStatusDTO body) {
        log.info("批量修改文章发布状态: count={}, status={}", body.getIds().size(), body.getStatus());
        articleService.changeStatusBatch(body.getIds(), body.getStatus());
        return Result.ok(null);
    }

    /**
     * 批量将文章移入回收站
     *
     * @param body 批量操作参数
     * @return 成功结果
     */
    @PostMapping("/batch-recycle")
    @SaCheckPermission("blog:article:delete")
    public Result<Void> recycle(@Valid @RequestBody BatchIdsDTO body) {
        log.info("批量移入回收站: count={}", body.getIds().size());
        articleService.recycleBatch(body.getIds());
        return Result.ok(null);
    }

    /**
     * 批量恢复回收站文章
     *
     * @param body 批量操作参数
     * @return 操作结果，数据为空
     */
    @PostMapping("/batch-restore")
    @SaCheckPermission("blog:article:restore")
    public Result<Void> restore(@Valid @RequestBody BatchIdsDTO body) {
        log.info("批量恢复回收站文章: count={}", body.getIds().size());
        articleService.restoreBatch(body.getIds());
        return Result.ok(null);
    }

    /**
     * 批量永久删除回收站文章
     *
     * @param body 批量操作参数
     * @return 成功结果
     */
    @PostMapping("/batch-permanent-delete")
    @SaCheckPermission({"blog:article:delete", "blog:article:purge"})
    public Result<Void> purge(@Valid @RequestBody BatchIdsDTO body) {
        log.info("批量永久删除文章: count={}", body.getIds().size());
        articleService.purgeBatch(body.getIds());
        return Result.ok(null);
    }
}
