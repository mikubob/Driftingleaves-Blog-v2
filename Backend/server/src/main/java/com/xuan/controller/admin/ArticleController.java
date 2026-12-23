package com.xuan.controller.admin;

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

import java.net.URI;

/**
 * 文章管理端前端控制器 - 提供后台文章管理相关的 REST API 接口
 * 包含文章分页查询、详情获取、草稿创建、内容更新、批量状态变更及回收站管理（移入、恢复、永久删除）等功能
 */
@Slf4j
@RestController
@RequestMapping("/admin/articles")
@RequiredArgsConstructor
public class ArticleController {

    private final IArticleService articleService;

    /**
     * 分页条件查询后台文章列表
     * 此接口用于后台文章列表页按关键词、分类、状态等条件筛选文章，需具备文章查询权限
     *
     * @param query 后台文章分页及条件查询参数
     * @return 封装后的后台文章分页结果（含总记录数与文章摘要列表）
     */
    @GetMapping
    @SaCheckPermission("blog:article:query")
    public Result<PageResult<ArticleAdminVO>> list(@Valid @ModelAttribute AdminArticleQueryDTO query) {
        log.info("分页查询后台文章列表");
        return Result.ok(articleService.adminArticles(query));
    }

    /**
     * 根据 ID 查询后台文章详情
     * 此接口用于后台编辑页加载指定文章的完整正文、标签及元信息，需具备文章查询权限
     *
     * @param articleId 文章主键 ID 字符串
     * @return 封装后的后台文章详情对象
     */
    @GetMapping("/{articleId}")
    @SaCheckPermission("blog:article:query")
    public Result<ArticleAdminDetailVO> detail(@PathVariable String articleId) {
        log.info("根据 ID 查询后台文章详情: articleId={}", articleId);
        return Result.ok(articleService.detail(IdUtils.parse(articleId)));
    }

    /**
     * 创建文章草稿
     * 此接口用于后台新建文章草稿，创建成功后返回 201 状态码及新资源的 Location 响应头，需具备文章创建权限
     *
     * @param body 文章写入参数（包含标题、内容、分类、标签等信息）
     * @return HTTP 201 响应实体，携带 Location 响应头及新建文章详情
     */
    @PostMapping
    @SaCheckPermission("blog:article:create")
    public ResponseEntity<Result<ArticleAdminDetailVO>> create(@Valid @RequestBody ArticleWriteDTO body) {
        log.info("创建文章草稿");
        // 1. 创建文章草稿并获取新建详情
        ArticleAdminDetailVO result = articleService.create(body);
        // 2. 构建新资源 Location 地址并返回 201 响应
        String location = "/api/v1/admin/articles/" + result.getArticleId();
        return ResponseEntity.created(URI.create(location)).body(Result.ok(result));
    }

    /**
     * 根据 ID 更新文章
     * 此接口用于后台保存已存在文章的完整内容与属性修改，需具备文章更新权限
     *
     * @param articleId 文章主键 ID 字符串
     * @param body 完整文章内容更新参数（按 Update 分组校验）
     * @return 封装后的更新完成文章详情对象
     */
    @PutMapping("/{articleId}")
    @SaCheckPermission("blog:article:update")
    public Result<ArticleAdminDetailVO> update(@PathVariable String articleId,
            @Validated(ArticleWriteDTO.Update.class) @RequestBody ArticleWriteDTO body) {
        log.info("更新文章: articleId={}", articleId);
        return Result.ok(articleService.update(IdUtils.parse(articleId), body));
    }

    /**
     * 批量发布或下架文章
     * 此接口用于后台批量切换指定文章的发布状态，需具备文章发布权限
     *
     * @param body 批量状态变更参数（包含文章 ID 列表与目标状态值）
     * @return 统一成功响应，data 字段为空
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
     * 此接口用于后台对指定文章执行逻辑删除并移入回收站，需具备文章删除权限
     *
     * @param body 批量操作参数（包含待移入回收站的文章 ID 列表）
     * @return 统一成功响应，data 字段为空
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
     * 此接口用于将回收站中的指定文章批量恢复至正常管理列表，需具备文章恢复权限
     *
     * @param body 批量操作参数（包含待恢复的文章 ID 列表）
     * @return 统一成功响应，data 字段为空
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
     * 此接口用于彻底清理回收站中的指定文章及关联数据，操作不可恢复，需同时具备删除与清理权限
     *
     * @param body 批量操作参数（包含待永久删除的文章 ID 列表）
     * @return 统一成功响应，data 字段为空
     */
    @PostMapping("/batch-permanent-delete")
    @SaCheckPermission({"blog:article:delete", "blog:article:purge"})
    public Result<Void> purge(@Valid @RequestBody BatchIdsDTO body) {
        log.info("批量永久删除文章: count={}", body.getIds().size());
        articleService.purgeBatch(body.getIds());
        return Result.ok(null);
    }
}
