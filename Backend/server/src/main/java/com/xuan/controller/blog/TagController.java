package com.xuan.controller.blog;

import com.xuan.dto.PageQueryDTO;
import com.xuan.result.PageResult;
import com.xuan.result.Result;
import com.xuan.service.ITagService;
import com.xuan.vo.TagPublicDetailVO;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 标签前端控制器 - 提供博客端公开文章标签查询相关的 REST API 接口
 * 面向博客前台，提供公开文章标签分页列表查询及按 slug 查看标签详情功能
 */
@Slf4j
@RestController("blogTagController")
@RequestMapping("/blog/tags")
@RequiredArgsConstructor
public class TagController {

    private final ITagService tagService;

    /**
     * 分页查询公开标签列表
     * 此接口用于博客前台分页获取已公开展示的文章标签及其关联文章统计信息
     *
     * @param query 分页查询参数对象，包含页码与每页条数
     * @return 统一响应结果，包含公开标签分页数据 {@link PageResult}（元素为 {@link TagPublicDetailVO}）
     */
    @GetMapping
    public Result<PageResult<TagPublicDetailVO>> list(@Valid @ModelAttribute PageQueryDTO query) {
        log.info("分页查询公开标签列表");
        return Result.ok(tagService.publicTags(query));
    }

    /**
     * 根据 slug 查询公开标签详情
     * 此接口用于博客前台标签专题页根据唯一路径标识获取标签详细信息
     *
     * @param slug 标签唯一路径标识，仅允许字母、数字与连字符，最大长度 100
     * @return 统一响应结果，包含公开标签详情视图 {@link TagPublicDetailVO}
     */
    @GetMapping("/{slug}")
    public Result<TagPublicDetailVO> detail(@PathVariable @Size(max = 100)
            @Pattern(regexp = "[A-Za-z0-9]+(?:-[A-Za-z0-9]+)*") String slug) {
        log.info("根据 slug 查询公开标签详情: slug={}", slug);
        return Result.ok(tagService.publicDetail(slug));
    }
}
