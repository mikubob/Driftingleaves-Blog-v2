package com.xuan.controller.admin;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.xuan.dto.BatchIdsDTO;
import com.xuan.dto.LinkBatchStatusDTO;
import com.xuan.dto.LinkCreateDTO;
import com.xuan.dto.LinkQueryDTO;
import com.xuan.dto.LinkWriteDTO;
import com.xuan.dto.ManualOrderDTO;
import com.xuan.entity.BlogFriendLink;
import com.xuan.result.PageResult;
import com.xuan.result.Result;
import com.xuan.service.IFriendLinkService;
import com.xuan.utils.IdUtils;
import com.xuan.vo.AdminLinkVO;
import com.xuan.vo.LinkVO;
import com.xuan.vo.ManualOrderVO;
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
import java.util.List;

/**
 * 友情链接管理端前端控制器 - 提供后台友情链接管理相关的 REST API 接口
 * 包含友链排序查询与保存、分页列表查询、详情获取、新增、编辑、批量状态变更及批量删除等功能
 */
@Slf4j
@RestController
@RequestMapping("/admin/links")
@RequiredArgsConstructor
public class FriendLinkController {

    private final IFriendLinkService friendLinkService;

    /**
     * 查询友情链接排序列表
     * 此接口用于后台获取友情链接当前的手动排序序列，供拖拽排序展示，需具备友链更新权限
     *
     * @return 封装后的友情链接排序项列表
     */
    @GetMapping("/sort-order")
    @SaCheckPermission("blog:link:update")
    public Result<List<ManualOrderVO>> manualOrder() {
        log.info("查询友情链接排序");
        return Result.ok(friendLinkService.manualOrder());
    }

    /**
     * 保存友情链接排序
     * 此接口用于持久化后台调整后的友情链接完整展示顺序，需具备友链更新权限
     *
     * @param body 手动排序提交参数（包含按新顺序排列的完整友链 ID 列表）
     * @return 统一成功响应，data 字段为空
     */
    @PutMapping("/sort-order")
    @SaCheckPermission("blog:link:update")
    public Result<Void> saveManualOrder(@Valid @RequestBody ManualOrderDTO body) {
        log.info("保存友情链接排序");
        friendLinkService.saveManualOrder(body.getIds());
        return Result.ok(null);
    }

    /**
     * 分页查询友情链接列表
     * 此接口用于后台按关键词、审核或展示状态等条件分页检索友情链接，需具备友链查询权限
     *
     * @param query 友情链接分页及条件查询参数
     * @return 封装后的后台友情链接分页结果
     */
    @GetMapping
    @SaCheckPermission("blog:link:query")
    public Result<PageResult<AdminLinkVO>> list(@Valid @ModelAttribute LinkQueryDTO query) {
        log.info("分页查询友情链接列表");
        return Result.ok(friendLinkService.listLinks(query));
    }

    /**
     * 根据 ID 查询友情链接详情
     * 此接口用于后台获取单条友情链接的完整配置与审核信息，需具备友链查询权限
     *
     * @param linkId 友情链接主键 ID 字符串
     * @return 封装后的后台友情链接详情对象
     */
    @GetMapping("/{linkId}")
    @SaCheckPermission("blog:link:query")
    public Result<AdminLinkVO> detail(@PathVariable String linkId) {
        log.info("根据 ID 查询友情链接详情: linkId={}", linkId);
        return Result.ok(friendLinkService.detail(IdUtils.parse(linkId)));
    }

    /**
     * 创建友情链接
     * 此接口用于后台新增友情链接，创建成功后返回 201 状态码及新资源 Location 响应头，需具备友链创建权限
     *
     * @param body 友情链接创建参数（包含站点名称、链接地址、图标、简介等）
     * @return HTTP 201 响应实体，携带 Location 响应头及新建友链详情
     */
    @PostMapping
    @SaCheckPermission("blog:link:create")
    public ResponseEntity<Result<LinkVO>> create(@Valid @RequestBody LinkCreateDTO body) {
        log.info("创建友情链接");
        // 1. 创建友情链接记录
        BlogFriendLink link = friendLinkService.create(body);
        // 2. 构建新资源 Location 地址并返回 201 响应
        String location = "/api/v1/admin/links/" + link.getLinkId();
        return ResponseEntity.created(URI.create(location)).body(Result.ok(LinkVO.from(link)));
    }

    /**
     * 根据 ID 更新友情链接
     * 此接口用于后台修改指定友情链接的站点资料与展示信息，需具备友链更新权限
     *
     * @param linkId 友情链接主键 ID 字符串
     * @param body 友情链接更新参数（按 Update 分组校验）
     * @return 封装后的更新完成友链详情对象
     */
    @PutMapping("/{linkId}")
    @SaCheckPermission("blog:link:update")
    public Result<LinkVO> update(@PathVariable String linkId,
            @Validated(LinkWriteDTO.Update.class) @RequestBody LinkWriteDTO body) {
        log.info("更新友情链接: linkId={}", linkId);
        return Result.ok(LinkVO.from(friendLinkService.update(IdUtils.parse(linkId), body)));
    }

    /**
     * 批量修改友情链接状态
     * 此接口用于后台批量更新指定友情链接的审核或上架状态，需具备友链更新权限
     *
     * @param body 批量友链状态变更参数（包含友链 ID 列表与目标状态）
     * @return 统一成功响应，data 字段为空
     */
    @PutMapping("/batch-status")
    @SaCheckPermission("blog:link:update")
    public Result<Void> status(@Valid @RequestBody LinkBatchStatusDTO body) {
        log.info("批量修改友情链接状态: count={}, status={}", body.getIds().size(), body.getStatus());
        friendLinkService.changeStatusBatch(body.getIds(), body.getStatus());
        return Result.ok(null);
    }

    /**
     * 批量删除友情链接
     * 此接口用于后台批量移除指定的友情链接记录，需具备友链删除权限
     *
     * @param body 批量删除参数（包含待删除的友链 ID 列表）
     * @return 统一成功响应，data 字段为空
     */
    @PostMapping("/batch-delete")
    @SaCheckPermission("blog:link:delete")
    public Result<Void> delete(@Valid @RequestBody BatchIdsDTO body) {
        log.info("批量删除友情链接: count={}", body.getIds().size());
        friendLinkService.deleteBatch(body.getIds());
        return Result.ok(null);
    }
}
