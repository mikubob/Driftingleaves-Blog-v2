package com.xuan.controller.admin;

import java.net.URI;
import cn.dev33.satoken.annotation.SaCheckPermission;
import com.xuan.dto.BatchBinaryStatusDTO;
import com.xuan.dto.BatchIdsDTO;
import com.xuan.dto.RoleCreateDTO;
import com.xuan.dto.RoleGrantDTO;
import com.xuan.dto.RoleQueryDTO;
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

/**
 * 管理端角色接口
 */
@Slf4j
@RestController
@RequestMapping("/admin/roles")
@RequiredArgsConstructor
public class RoleController {

    private final IRoleService roleService;

    /**
     * 分页查询角色列表
     *
     * @param query 查询参数
     * @return 角色分页结果
     */
    @GetMapping
    @SaCheckPermission("sys:role:query")
    public Result<PageResult<RoleVO>> list(@Valid @ModelAttribute RoleQueryDTO query) {
        log.info("分页查询角色列表");
        PageResult<RoleVO> pageResult = roleService.listRoles(query);
        return Result.ok(pageResult);
    }

    /**
     * 根据 ID 查询角色详情
     *
     * @param roleId 角色 ID
     * @return 角色详情
     */
    @GetMapping("/{roleId}")
    @SaCheckPermission("sys:role:query")
    public Result<RoleVO> detail(@PathVariable String roleId) {
        log.info("根据 ID 查询角色详情: roleId={}", roleId);
        return Result.ok(roleService.detail(IdUtils.parse(roleId)));
    }

    /**
     * 新增角色
     *
     * @param body 角色创建参数
     * @return 201 响应及详情 Location
     */
    @PostMapping
    @SaCheckPermission("sys:role:create")
    public ResponseEntity<Result<RoleVO>> create(@Valid @RequestBody RoleCreateDTO body) {
        log.info("新增角色: roleCode={}", body.getRoleCode());
        RoleVO role = roleService.create(body);
        String location = "/api/v1/admin/roles/" + role.getRoleId();
        return ResponseEntity.created(URI.create(location)).body(Result.ok(role));
    }

    /**
     * 根据 ID 更新角色
     *
     * @param roleId 角色 ID
     * @param body 角色更新参数
     * @return 更新后的角色详情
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
     *
     * @param body 批量状态变更参数
     * @return 操作结果，数据为空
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
     *
     * @param body 批量操作参数
     * @return 成功结果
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
     *
     * @param roleId 角色 ID
     * @param body 授权参数
     * @return 更新后的角色详情
     */
    @PutMapping("/{roleId}/grants")
    @SaCheckPermission("sys:role:grant")
    public Result<RoleVO> grants(@PathVariable String roleId,
            @Valid @RequestBody RoleGrantDTO body) {
        log.info("更新角色授权: roleId={}", roleId);
        return Result.ok(roleService.grants(IdUtils.parse(roleId), body));
    }
}
