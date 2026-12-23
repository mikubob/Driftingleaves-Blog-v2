package com.xuan.controller.admin;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.xuan.dto.BatchBinaryStatusDTO;
import com.xuan.dto.BatchIdsDTO;
import com.xuan.dto.KeywordStatusQueryDTO;
import com.xuan.dto.RoleCreateDTO;
import com.xuan.dto.RoleGrantDTO;
import com.xuan.dto.RoleUpdateDTO;
import com.xuan.result.PageResult;
import com.xuan.result.Result;
import com.xuan.service.IRoleService;
import com.xuan.utils.IdUtils;
import com.xuan.vo.RoleVO;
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
 * 角色管理端前端控制器 - 提供后台角色管理相关的 REST API 接口
 * 包含角色分页查询、详情获取、新增、编辑、批量状态变更、批量删除以及权限与菜单授权等功能
 */
@Slf4j
@RestController
@RequestMapping("/admin/roles")
@RequiredArgsConstructor
public class RoleController {

    private final IRoleService roleService;

    /**
     * 分页查询角色列表
     * 此接口用于后台按关键词和启用状态分页检索系统角色，需具备角色查询权限
     *
     * @param query 关键词与状态分页查询参数
     * @return 封装后的角色分页结果
     */
    @GetMapping
    @SaCheckPermission("sys:role:query")
    public Result<PageResult<RoleVO>> list(@Valid @ModelAttribute KeywordStatusQueryDTO query) {
        log.info("分页查询角色列表");
        return Result.ok(roleService.listRoles(query));
    }

    /**
     * 根据 ID 查询角色详情
     * 此接口用于后台获取指定角色的基本信息及已绑定的权限和菜单集合，需具备角色查询权限
     *
     * @param roleId 角色主键 ID 字符串
     * @return 封装后的角色详情对象
     */
    @GetMapping("/{roleId}")
    @SaCheckPermission("sys:role:query")
    public Result<RoleVO> detail(@PathVariable String roleId) {
        log.info("根据 ID 查询角色详情: roleId={}", roleId);
        return Result.ok(roleService.detail(IdUtils.parse(roleId)));
    }

    /**
     * 新增系统角色
     * 此接口用于后台创建新的系统角色，成功后返回 201 状态码及新资源 Location 响应头，需具备角色创建权限
     *
     * @param body 角色创建参数（包含角色编码、名称、描述等信息）
     * @return HTTP 201 响应实体，携带 Location 响应头及新建角色详情
     */
    @PostMapping
    @SaCheckPermission("sys:role:create")
    public ResponseEntity<Result<RoleVO>> create(@Valid @RequestBody RoleCreateDTO body) {
        log.info("新增角色: roleCode={}", body.getRoleCode());
        // 1. 新增系统角色记录
        RoleVO role = roleService.create(body);
        // 2. 构建新资源 Location 地址并返回 201 响应
        String location = "/api/v1/admin/roles/" + role.getRoleId();
        return ResponseEntity.created(URI.create(location)).body(Result.ok(role));
    }

    /**
     * 根据 ID 更新角色
     * 此接口用于后台修改指定角色的名称、描述等基础属性，需具备角色更新权限
     *
     * @param roleId 角色主键 ID 字符串
     * @param body 角色更新参数
     * @return 封装后的更新完成角色详情对象
     */
    @PutMapping("/{roleId}")
    @SaCheckPermission("sys:role:update")
    public Result<RoleVO> update(@PathVariable String roleId,
            @Valid @RequestBody RoleUpdateDTO body) {
        log.info("更新角色: roleId={}", roleId);
        return Result.ok(roleService.update(IdUtils.parse(roleId), body));
    }

    /**
     * 批量修改角色状态
     * 此接口用于后台批量启用或停用指定系统角色，需具备角色更新权限
     *
     * @param body 批量二值状态变更参数（包含角色 ID 列表与目标状态）
     * @return 统一成功响应，data 字段为空
     */
    @PutMapping("/batch-status")
    @SaCheckPermission("sys:role:update")
    public Result<Void> status(@Valid @RequestBody BatchBinaryStatusDTO body) {
        log.info("批量修改角色状态: count={}, status={}", body.getIds().size(), body.getStatus());
        roleService.changeStatusBatch(body.getIds(), body.getStatus());
        return Result.ok(null);
    }

    /**
     * 批量删除角色
     * 此接口用于后台批量移除指定的系统角色记录，需具备角色删除权限
     *
     * @param body 批量操作参数（包含待删除的角色 ID 列表）
     * @return 统一成功响应，data 字段为空
     */
    @PostMapping("/batch-delete")
    @SaCheckPermission("sys:role:delete")
    public Result<Void> delete(@Valid @RequestBody BatchIdsDTO body) {
        log.info("批量删除角色: count={}", body.getIds().size());
        roleService.deleteBatch(body.getIds());
        return Result.ok(null);
    }

    /**
     * 根据 ID 更新角色权限与菜单授权
     * 此接口用于后台全量覆盖配置指定角色的权限点与后台菜单访问授权，需具备角色授权权限
     *
     * @param roleId 角色主键 ID 字符串
     * @param body 角色授权参数（包含授予的权限 ID 与菜单 ID 集合）
     * @return 封装后的授权更新完成角色详情对象
     */
    @PutMapping("/{roleId}/grants")
    @SaCheckPermission("sys:role:grant")
    public Result<RoleVO> grants(@PathVariable String roleId,
            @Valid @RequestBody RoleGrantDTO body) {
        log.info("更新角色授权: roleId={}", roleId);
        return Result.ok(roleService.grants(IdUtils.parse(roleId), body));
    }
}
