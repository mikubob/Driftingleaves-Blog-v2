package com.xuan.controller.admin;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.xuan.dto.BatchIdsDTO;
import com.xuan.dto.KeywordPageQueryDTO;
import com.xuan.dto.TagWriteDTO;
import com.xuan.entity.BlogTag;
import com.xuan.result.PageResult;
import com.xuan.result.Result;
import com.xuan.service.ITagService;
import com.xuan.utils.IdUtils;
import com.xuan.vo.TagAdminVO;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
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
 * 文章标签管理端前端控制器 - 提供后台文章标签管理相关的 REST API 接口
 * 包含标签分页查询、详情获取、新增、编辑及批量删除等功能
 */
@Slf4j
@RestController
@RequestMapping("/admin/tags")
@RequiredArgsConstructor
public class TagController {

    private final ITagService tagService;

    /**
     * 分页查询标签列表
     * 此接口用于后台按关键词分页检索文章标签，并转换为管理端视图返回，需具备标签查询权限
     *
     * @param query 关键词分页查询参数
     * @return 封装后的后台标签分页结果
     */
    @GetMapping
    @SaCheckPermission("blog:tag:query")
    public Result<PageResult<TagAdminVO>> list(@Valid @ModelAttribute KeywordPageQueryDTO query) {
        log.info("分页查询标签列表");
        // 1. 分页查询标签实体数据
        PageResult<BlogTag> pageResult = tagService.listTags(query);
        // 2. 转换为管理端视图对象并返回
        return Result.ok(pageResult.map(TagAdminVO::from));
    }

    /**
     * 根据 ID 查询标签详情
     * 此接口用于后台获取单个文章标签的名称、别名及关联文章统计等信息，需具备标签查询权限
     *
     * @param tagId 标签主键 ID 字符串
     * @return 封装后的后台标签详情对象
     */
    @GetMapping("/{tagId}")
    @SaCheckPermission("blog:tag:query")
    public Result<TagAdminVO> detail(@PathVariable String tagId) {
        log.info("根据 ID 查询标签详情: tagId={}", tagId);
        return Result.ok(TagAdminVO.from(tagService.detail(IdUtils.parse(tagId))));
    }

    /**
     * 创建文章标签
     * 此接口用于后台新增文章标签，创建成功后返回 201 状态码及新资源 Location 响应头，需具备标签创建权限
     *
     * @param body 标签创建参数（包含标签名称、别名等）
     * @return HTTP 201 响应实体，携带 Location 响应头及新建标签详情
     */
    @PostMapping
    @SaCheckPermission("blog:tag:create")
    public ResponseEntity<Result<TagAdminVO>> create(@Valid @RequestBody TagWriteDTO body) {
        log.info("创建标签");
        // 1. 创建文章标签记录
        BlogTag tag = tagService.create(body);
        // 2. 构建新资源 Location 地址并返回 201 响应
        String location = "/api/v1/admin/tags/" + tag.getTagId();
        return ResponseEntity.created(URI.create(location)).body(Result.ok(TagAdminVO.from(tag)));
    }

    /**
     * 根据 ID 更新标签
     * 此接口用于后台修改指定文章标签的名称与别名等属性，需具备标签更新权限
     *
     * @param tagId 标签主键 ID 字符串
     * @param body 标签更新参数
     * @return 封装后的更新完成标签详情对象
     */
    @PutMapping("/{tagId}")
    @SaCheckPermission("blog:tag:update")
    public Result<TagAdminVO> update(@PathVariable String tagId,
            @Valid @RequestBody TagWriteDTO body) {
        log.info("更新标签: tagId={}", tagId);
        return Result.ok(TagAdminVO.from(tagService.update(IdUtils.parse(tagId), body)));
    }

    /**
     * 批量删除标签
     * 此接口用于后台批量移除指定的文章标签记录，需具备标签删除权限
     *
     * @param body 批量删除参数（包含待删除的标签 ID 列表）
     * @return 统一成功响应，data 字段为空
     */
    @PostMapping("/batch-delete")
    @SaCheckPermission("blog:tag:delete")
    public Result<Void> delete(@Valid @RequestBody BatchIdsDTO body) {
        log.info("批量删除标签: count={}", body.getIds().size());
        tagService.deleteBatch(body.getIds());
        return Result.ok(null);
    }
}
