package com.xuan.service.impl;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.xuan.annotation.OperationLog;
import com.xuan.constant.ErrorCodeConstant;
import com.xuan.constant.MessageConstant;
import com.xuan.dto.PermissionCreateDTO;
import com.xuan.dto.PermissionQueryDTO;
import com.xuan.dto.PermissionUpdateDTO;
import com.xuan.entity.SysPermission;
import com.xuan.enumeration.OperationLogType;
import com.xuan.exception.BusinessException;
import com.xuan.handler.AdminGuard;
import com.xuan.handler.AuthorizationProvider;
import com.xuan.mapper.PermissionMapper;
import com.xuan.mapper.UserMapper;
import com.xuan.result.PageResult;
import com.xuan.service.IPermissionService;
import com.xuan.utils.BatchUtils;
import com.xuan.utils.SessionUtils;
import com.xuan.vo.PermissionVO;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/**
 * 权限字典服务实现类，管理权限资料、启停和删除。
 * 可能影响管理员资格的变更须先获取保护锁。
 * 删除或启停权限时检查有效管理员，Redis 撤销会话失败则回滚数据库事务。
 */
@Service
@RequiredArgsConstructor
public class PermissionServiceImpl implements IPermissionService {

    private final PermissionMapper permissionMapper;
    private final UserMapper userMapper;
    private final AdminGuard adminGuard;
    private final AuthorizationService authorizationService;
    private final SessionUtils sessionUtils;

    /**
     * 分页查询权限，在同一个只读事务中先检查后台入口和查询权限，列表和总数使用相同条件。
     *
     * @param query 已校验的分页、字面关键词、模块和状态
     * @return 权限 ID 升序分页；SELF 不缩小全局字典
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PageResult<PermissionVO> listPermissions(PermissionQueryDTO query) {
        adminGuard.requireScope("sys:permission:query");
        Page<SysPermission> page = new Page<>(query.getPage(), query.getPageSize());
        IPage<SysPermission> result = permissionMapper.permissionPage(page, query);
        IPage<PermissionVO> views = result.convert(this::view);
        return PageResult.from(views);
    }

    /**
     * 根据 ID 查询权限详情，在同一个只读事务中先检查权限，禁用的权限也能查。
     *
     * @param permissionId 全局权限 ID
     * @return 详情，不存在返回 404
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PermissionVO detail(long permissionId) {
        adminGuard.requireScope("sys:permission:query");
        SysPermission permission = permissionMapper.selectById(permissionId);
        return view(requirePermission(permission));
    }

    /**
     * 创建权限，不自动授予任何角色。
     *
     * @param request 已校验的创建资料及默认值
     * @return 回查数据库审计时间后的字典项；唯一冲突使事务回滚
     */
    @Override
    @Transactional
    @OperationLog(type = OperationLogType.CREATE, target = "sys:permission", permission = "sys:permission:create")
    public PermissionVO create(PermissionCreateDTO request) {
        adminGuard.requireScope("sys:permission:create");

        // 只填写允许创建的权限字段。
        SysPermission permission = SysPermission.builder()
                .permissionCode(request.getPermissionCode())
                .permissionName(request.getPermissionName())
                .module(request.getModule())
                .description(request.getDescription())
                .status(request.getStatus())
                .build();

        // 保存权限并回查数据库生成的时间。
        permissionMapper.insert(permission);
        SysPermission created = permissionMapper.selectById(permission.getPermissionId());
        return view(created);
    }

    /**
     * 更新权限资料，保留权限编码、状态和已有的角色及菜单关联。
     *
     * @param permissionId 目标权限
     * @param request 全部允许字段，不接受权限码
     * @return 新资料；不修改状态或授权关联，写入失败整笔回滚
     */
    @Override
    @Transactional
    @OperationLog(type = OperationLogType.UPDATE, target = "sys:permission",
            permission = "sys:permission:update", targetIdArgument = 0)
    public PermissionVO update(long permissionId, PermissionUpdateDTO request) {
        adminGuard.requireScope("sys:permission:update");
        SysPermission permission = requirePermission(permissionMapper.selectById(permissionId));

        // 只修改资料，保留状态、角色关联和菜单访问限制。
        permission.setPermissionName(request.getPermissionName());
        permission.setModule(request.getModule());
        permission.setDescription(request.getDescription());
        permissionMapper.updatePermission(permission);
        SysPermission updated = permissionMapper.selectById(permissionId);
        return view(updated);
    }

    /**
     * 批量删除权限，先检查整批目标，删除后撤销所有受影响用户的会话。
     *
     * @param items 选中的记录 ID
     */
    @Override
    @Transactional
    @OperationLog(type = OperationLogType.BATCH_DELETE, target = "sys:permission", permission = "sys:permission:delete")
    public void deleteBatch(List<String> items) {
        lockAdminGuard();
        adminGuard.requireScope("sys:permission:delete");
        List<Long> sorted = BatchUtils.ids(items);
        Set<Long> affected = new TreeSet<>();
        for (long permissionId : sorted) {
            affected.addAll(permissionMapper.userIds(permissionId));
        }

        for (long permissionId : sorted) {
            SysPermission permission = requirePermission(permissionMapper.selectById(permissionId));
            requireDeletable(permission);
        }

        // 先清理角色对该权限的授权，再删权限。
        for (long permissionId : sorted) {
            permissionMapper.deleteRoleGrants(permissionId);
            permissionMapper.deleteById(permissionId);
        }

        // 确认还有有效管理员，再撤销受影响用户的会话。
        requireRemainingAdmin();
        revoke(affected);
    }

    /**
     * 批量切换状态，先检查整批目标，再按最终状态保护管理员，最后撤销受影响用户会话。
     *
     * @param items 选中的记录 ID
     * @param status 目标启用状态
     */
    @Override
    @Transactional
    @OperationLog(type = OperationLogType.BATCH_STATUS, target = "sys:permission", permission = "sys:permission:update")
    public void changeStatusBatch(List<String> items, int status) {
        lockAdminGuard();
        adminGuard.requireScope("sys:permission:update");
        List<Long> sorted = BatchUtils.ids(items);
        List<SysPermission> rows = permissionMapper.selectByIds(sorted);
        BatchUtils.requireCount(sorted, rows.size(), MessageConstant.PERMISSION_NOT_FOUND);

        // 只更新状态变化的权限，汇总需要撤销会话的用户。
        Set<Long> revoked = new TreeSet<>();
        boolean protect = false;
        for (SysPermission row : rows) {
            long id = row.getPermissionId();
            if (row.getStatus() != status) {
                permissionMapper.updateStatus(id, status);
                row.setStatus(status);
                revoked.addAll(permissionMapper.userIds(id));
                protect |= AuthorizationProvider.ADMIN_PERMISSIONS.contains(row.getPermissionCode());
            }
        }

        // 管理权限发生变化时，按整批修改后的结果检查有效管理员。
        if (protect) {
            requireRemainingAdmin();
        }

        // 撤销受影响用户的会话。
        revoke(revoked);
    }

    /** 在保护锁内检查变更后的有效管理员人数，失去最后一人则回滚。 */
    private void requireRemainingAdmin() {
        if (userMapper.effectiveAdminCount(AuthorizationProvider.ADMIN_PERMISSIONS) == 0) {
            throw new BusinessException(HttpStatus.CONFLICT.value(), ErrorCodeConstant.LAST_ADMIN, MessageConstant.LAST_ADMIN_REQUIRED);
        }
    }

    /**
     * 内置权限和仍被菜单引用的权限均不可删除，避免意外移除访问限制。
     *
     * @param permission 权限
     */
    private void requireDeletable(SysPermission permission) {
        // 1. 保护后台入口等关键权限
        String code = permission.getPermissionCode();
        if (AuthorizationProvider.ADMIN_PERMISSIONS.contains(code)
                || AuthorizationProvider.ARTICLE_PERMISSIONS.contains(code)
                || AuthorizationProvider.TAXONOMY_PERMISSIONS.contains(code)
                || AuthorizationProvider.INTERACTION_PERMISSIONS.contains(code)
                || AuthorizationProvider.SITE_PERMISSIONS.contains(code)
                || AuthorizationProvider.FILE_PERMISSIONS.contains(code)
                || AuthorizationProvider.EXTENDED_PERMISSIONS.contains(code)) {
            throw new BusinessException(HttpStatus.CONFLICT.value(), ErrorCodeConstant.STATE_CONFLICT, MessageConstant.BUILT_IN_PERMISSION_CANNOT_DELETE);
        }

        // 2. 检查菜单等关联引用
        if (permissionMapper.menuReferences(permission.getPermissionId()) != 0) {
            throw new BusinessException(HttpStatus.CONFLICT.value(), ErrorCodeConstant.RESOURCE_IN_USE, MessageConstant.PERMISSION_IN_USE);
        }
    }

    /** 先锁固定管理员角色行，防止并发写入同时通过最后有效管理员检查。 */
    private void lockAdminGuard() {
        if (userMapper.lockAdminGuard() == null) {
            throw new BusinessException(HttpStatus.SERVICE_UNAVAILABLE.value(),
                    ErrorCodeConstant.SERVICE_UNAVAILABLE, MessageConstant.ADMIN_ROLE_NOT_INITIALIZED);
        }
    }

    /**
     * 撤销会话，并在事务提交后失效这些用户的授权缓存。
     *
     * @param affected 已去重的关联用户；Redis 失败直接抛出使数据库事务回滚
     */
    private void revoke(Collection<Long> affected) {
        for (long userId : affected) {
            sessionUtils.revokeAll(userId);
        }
        authorizationService.evictAfterCommit(affected);
    }

    /**
     * 检查权限记录是否存在，先校验操作权限，禁用记录也能查。
     *
     * @param permission 数据库查询结果
     * @return 存在的实体；不存在抛出 404
     */
    private SysPermission requirePermission(SysPermission permission) {
        if (permission == null) {
            throw new BusinessException(HttpStatus.NOT_FOUND.value(), ErrorCodeConstant.NOT_FOUND, MessageConstant.PERMISSION_NOT_FOUND);
        }
        return permission;
    }

    /**
     * 只返回允许展示的权限资料，调用方要在同一个只读事务内读取。
     *
     * @param permission 已确认存在的实体
     * @return 对外字段及数据库维护的 UTC 审计时间
     */
    private PermissionVO view(SysPermission permission) {
        return PermissionVO.builder()
                .permissionId(permission.getPermissionId())
                .permissionCode(permission.getPermissionCode())
                .permissionName(permission.getPermissionName())
                .module(permission.getModule())
                .description(permission.getDescription())
                .status(permission.getStatus())
                .createTime(permission.getCreateTime())
                .updateTime(permission.getUpdateTime())
                .build();
    }
}
