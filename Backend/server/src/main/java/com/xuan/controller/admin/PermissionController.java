package com.xuan.controller.admin;

import java.net.URI;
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

/**
 * 管理端权限接口
 */
@Slf4j
@RestController
@RequestMapping("/admin/permissions")
@RequiredArgsConstructor
public class PermissionController {

    private final IPermissionService permissionService;

    /**
     * 分页查询权限列表
     *
     * @param query 查询参数
     * @return 权限分页结果
     */
    @GetMapping
    @SaCheckPermission("sys:permission:query")
    public Result<PageResult<PermissionVO>> list(@Valid @ModelAttribute PermissionQueryDTO query) {
        log.info("分页查询权限列表");
        PageResult<PermissionVO> pageResult = permissionService.listPermissions(query);
        return Result.ok(pageResult);
    }

    /**
     * 根据 ID 查询权限详情
     *
     * @param permissionId 权限 ID
     * @return 权限详情
     */
    @GetMapping("/{permissionId}")
    @SaCheckPermission("sys:permission:query")
    public Result<PermissionVO> detail(@PathVariable String permissionId) {
        log.info("根据 ID 查询权限详情: permissionId={}", permissionId);
        return Result.ok(permissionService.detail(IdUtils.parse(permissionId)));
    }

    /**
     * 新增权限
     *
     * @param body 权限创建参数
     * @return 201 响应及详情 Location
     */
    @PostMapping
    @SaCheckPermission("sys:permission:create")
    public ResponseEntity<Result<PermissionVO>> create(@Valid @RequestBody PermissionCreateDTO body) {
        log.info("新增权限: permissionCode={}", body.getPermissionCode());
        PermissionVO permission = permissionService.create(body);
        String location = "/api/v1/admin/permissions/" + permission.getPermissionId();
        return ResponseEntity.created(URI.create(location)).body(Result.ok(permission));
    }

    /**
     * 根据 ID 更新权限
     *
     * @param permissionId 权限 ID
     * @param body 权限更新参数
     * @return 更新后的权限详情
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
     *
     * @param body 批量状态变更参数
     * @return 操作结果，数据为空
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
     *
     * @param body 批量操作参数
     * @return 成功结果
     */
    @PostMapping("/batch-delete")
    @SaCheckPermission("sys:permission:delete")
    public Result<Void> delete(@Valid @RequestBody BatchIdsDTO body) {
        log.info("批量删除权限: count={}", body.getIds().size());
        permissionService.deleteBatch(body.getIds());
        return Result.ok(null);
    }
}
