package com.xuan.controller.admin;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.xuan.dto.BatchBinaryStatusDTO;
import com.xuan.dto.BatchIdsDTO;
import com.xuan.dto.PermissionCreateDTO;
import com.xuan.dto.PermissionQueryDTO;
import com.xuan.dto.PermissionUpdateDTO;
import com.xuan.result.PageResult;
import com.xuan.result.Result;
import com.xuan.service.IPermissionService;
import com.xuan.utils.IdUtils;
import com.xuan.vo.PermissionVO;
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
 * 权限管理端前端控制器 - 提供后台权限管理相关的 REST API 接口
 * 包含权限分页查询、详情获取、新增、编辑、批量状态变更及批量删除等功能
 */
@Slf4j
@RestController
@RequestMapping("/admin/permissions")
@RequiredArgsConstructor
public class PermissionController {

    private final IPermissionService permissionService;

    /**
     * 分页查询权限列表
     * 此接口用于后台按权限编码、模块、状态等条件分页检索系统权限定义，需具备权限查询权限
     *
     * @param query 权限分页及条件查询参数
     * @return 封装后的权限分页结果
     */
    @GetMapping
    @SaCheckPermission("sys:permission:query")
    public Result<PageResult<PermissionVO>> list(@Valid @ModelAttribute PermissionQueryDTO query) {
        log.info("分页查询权限列表");
        return Result.ok(permissionService.listPermissions(query));
    }

    /**
     * 根据 ID 查询权限详情
     * 此接口用于后台获取单条权限项的编码、名称、描述与状态信息，需具备权限查询权限
     *
     * @param permissionId 权限主键 ID 字符串
     * @return 封装后的权限详情对象
     */
    @GetMapping("/{permissionId}")
    @SaCheckPermission("sys:permission:query")
    public Result<PermissionVO> detail(@PathVariable String permissionId) {
        log.info("根据 ID 查询权限详情: permissionId={}", permissionId);
        return Result.ok(permissionService.detail(IdUtils.parse(permissionId)));
    }

    /**
     * 新增系统权限
     * 此接口用于后台创建新的权限标识项，成功后返回 201 状态码及新资源 Location 响应头，需具备权限创建权限
     *
     * @param body 权限创建参数（包含权限编码、名称、描述等信息）
     * @return HTTP 201 响应实体，携带 Location 响应头及新建权限详情
     */
    @PostMapping
    @SaCheckPermission("sys:permission:create")
    public ResponseEntity<Result<PermissionVO>> create(@Valid @RequestBody PermissionCreateDTO body) {
        log.info("新增权限: permissionCode={}", body.getPermissionCode());
        // 1. 新增系统权限记录
        PermissionVO permission = permissionService.create(body);
        // 2. 构建新资源 Location 地址并返回 201 响应
        String location = "/api/v1/admin/permissions/" + permission.getPermissionId();
        return ResponseEntity.created(URI.create(location)).body(Result.ok(permission));
    }

    /**
     * 根据 ID 更新权限
     * 此接口用于后台修改指定权限项的名称、描述或其他属性，需具备权限更新权限
     *
     * @param permissionId 权限主键 ID 字符串
     * @param body 权限更新参数
     * @return 封装后的更新完成权限详情对象
     */
    @PutMapping("/{permissionId}")
    @SaCheckPermission("sys:permission:update")
    public Result<PermissionVO> update(@PathVariable String permissionId,
            @Valid @RequestBody PermissionUpdateDTO body) {
        log.info("更新权限: permissionId={}", permissionId);
        return Result.ok(permissionService.update(IdUtils.parse(permissionId), body));
    }

    /**
     * 批量修改权限状态
     * 此接口用于后台批量启用或停用指定系统权限项，需具备权限更新权限
     *
     * @param body 批量二值状态变更参数（包含权限 ID 列表与目标状态）
     * @return 统一成功响应，data 字段为空
     */
    @PutMapping("/batch-status")
    @SaCheckPermission("sys:permission:update")
    public Result<Void> status(@Valid @RequestBody BatchBinaryStatusDTO body) {
        log.info("批量修改权限状态: count={}, status={}", body.getIds().size(), body.getStatus());
        permissionService.changeStatusBatch(body.getIds(), body.getStatus());
        return Result.ok(null);
    }

    /**
     * 批量删除权限
     * 此接口用于后台批量移除指定的系统权限项记录，需具备权限删除权限
     *
     * @param body 批量操作参数（包含待删除的权限 ID 列表）
     * @return 统一成功响应，data 字段为空
     */
    @PostMapping("/batch-delete")
    @SaCheckPermission("sys:permission:delete")
    public Result<Void> delete(@Valid @RequestBody BatchIdsDTO body) {
        log.info("批量删除权限: count={}", body.getIds().size());
        permissionService.deleteBatch(body.getIds());
        return Result.ok(null);
    }
}
