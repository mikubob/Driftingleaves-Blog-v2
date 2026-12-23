package com.xuan.controller.admin;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.xuan.dto.BatchIdsDTO;
import com.xuan.dto.PageViewQueryDTO;
import com.xuan.entity.BlogPageView;
import com.xuan.result.PageResult;
import com.xuan.result.Result;
import com.xuan.service.IPageViewService;
import com.xuan.vo.PageViewVO;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 浏览记录管理端前端控制器 - 提供后台浏览记录管理相关的 REST API 接口
 * 包含页面浏览记录分页检索及批量清理删除等功能
 */
@Slf4j
@RestController
@RequestMapping("/admin/page-views")
@RequiredArgsConstructor
public class PageViewController {

    private final IPageViewService pageViewService;

    /**
     * 分页查询浏览记录列表
     * 此接口用于后台按访客、路径、文章及时间范围等条件分页检索页面浏览日志，并转换为视图对象返回，需具备浏览记录查询权限
     *
     * @param query 浏览记录分页及条件查询参数
     * @return 封装后的浏览记录分页结果
     */
    @GetMapping
    @SaCheckPermission("blog:view:query")
    public Result<PageResult<PageViewVO>> list(@Valid @ModelAttribute PageViewQueryDTO query) {
        log.info("分页查询浏览记录列表");
        // 1. 分页查询浏览记录实体数据
        PageResult<BlogPageView> pageResult = pageViewService.listViews(query);
        // 2. 转换为视图对象并返回
        return Result.ok(pageResult.map(PageViewVO::from));
    }

    /**
     * 批量删除浏览记录
     * 此接口用于后台批量清理指定的页面浏览记录数据，需具备浏览记录删除权限
     *
     * @param body 批量删除参数（包含待删除的浏览记录 ID 列表）
     * @return 统一成功响应，data 字段为空
     */
    @PostMapping("/batch-delete")
    @SaCheckPermission("blog:view:delete")
    public Result<Void> delete(@Valid @RequestBody BatchIdsDTO body) {
        log.info("批量删除浏览记录: count={}", body.getIds().size());
        pageViewService.deleteBatch(body.getIds());
        return Result.ok(null);
    }
}
