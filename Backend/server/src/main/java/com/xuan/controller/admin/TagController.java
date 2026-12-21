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
 * 管理端文章标签接口
 */
@Slf4j
@RestController
@RequestMapping("/admin/tags")
@RequiredArgsConstructor
public class TagController {

    private final ITagService tagService;

    /**
     * 分页查询标签列表
     *
     * @param query 查询参数
     * @return 标签分页结果
     */
    @GetMapping
    @SaCheckPermission("blog:tag:query")
    public Result<PageResult<TagAdminVO>> list(@Valid @ModelAttribute KeywordPageQueryDTO query) {
        log.info("分页查询标签列表");
        PageResult<BlogTag> pageResult = tagService.listTags(query);
        return Result.ok(pageResult.map(TagAdminVO::from));
    }

    /**
     * 根据 ID 查询标签详情
     *
     * @param tagId 标签 ID
     * @return 标签详情
     */
    @GetMapping("/{tagId}")
    @SaCheckPermission("blog:tag:query")
    public Result<TagAdminVO> detail(@PathVariable String tagId) {
        log.info("根据 ID 查询标签详情: tagId={}", tagId);
        return Result.ok(TagAdminVO.from(tagService.detail(IdUtils.parse(tagId))));
    }

    /**
     * 创建标签
     *
     * @param body 标签创建参数
     * @return 201 响应及详情 Location
     */
    @PostMapping
    @SaCheckPermission("blog:tag:create")
    public ResponseEntity<Result<TagAdminVO>> create(@Valid @RequestBody TagWriteDTO body) {
        log.info("创建标签");
        BlogTag tag = tagService.create(body);
        String location = "/api/v1/admin/tags/" + tag.getTagId();
        return ResponseEntity.created(URI.create(location)).body(Result.ok(TagAdminVO.from(tag)));
    }

    /**
     * 根据 ID 更新标签
     *
     * @param tagId 标签 ID
     * @param body 标签更新参数
     * @return 更新后的标签详情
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
     *
     * @param body 批量删除参数
     * @return 成功结果
     */
    @PostMapping("/batch-delete")
    @SaCheckPermission("blog:tag:delete")
    public Result<Void> delete(@Valid @RequestBody BatchIdsDTO body) {
        log.info("批量删除标签: count={}", body.getIds().size());
        tagService.deleteBatch(body.getIds());
        return Result.ok(null);
    }
}
