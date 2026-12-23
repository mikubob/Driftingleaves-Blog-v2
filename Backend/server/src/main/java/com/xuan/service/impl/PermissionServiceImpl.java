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
 * 权限服务实现类
 * 维护权限字典，变更管理员资格时加锁检查，确保至少保留一名有效管理员。
 */
@Service
@RequiredArgsConstructor
public class PermissionServiceImpl implements IPermissionService {

    /**
     * 权限数据访问层
     */
    private final PermissionMapper permissionMapper;

    /**
     * 用户数据访问层（用于管理员保护锁及有效管理员人数校验）
     */
    private final UserMapper userMapper;

    /**
     * 后台访问与数据范围守卫
     */
    private final AdminGuard adminGuard;

    /**
     * 授权缓存管理服务
     */
    private final AuthorizationService authorizationService;

    /**
     * 会话管理工具类（用于撤销受影响用户的登录会话）
     */
    private final SessionUtils sessionUtils;

    /**
     * 分页查询权限字典
     * 在同一只读事务中先核验后台入口与查询权限，保证分页列表与总数使用一致快照。
     *
     * @param query 已校验的分页、字面关键词、模块和状态筛选条件
     * @return 按权限 ID 升序排列的分页结果；SELF 范围不缩小全局字典
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PageResult<PermissionVO> listPermissions(PermissionQueryDTO query) {
        // 1. 校验后台权限查询范围
        adminGuard.requireScope("sys:permission:query");

        // 2. 分页查询权限字典并转换为对外视图
        Page<SysPermission> page = new Page<>(query.getPage(), query.getPageSize());
        IPage<SysPermission> result = permissionMapper.permissionPage(page, query);
        IPage<PermissionVO> views = result.convert(this::view);
        return PageResult.from(views);
    }

    /**
     * 根据 ID 查询权限详情
     * 在同一只读事务中先校验权限，禁用状态的权限记录同样允许查看。
     *
     * @param permissionId 全局权限 ID
     * @return 权限详情视图，不存在时抛出 404 业务异常
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PermissionVO detail(long permissionId) {
        // 1. 校验后台权限查询范围
        adminGuard.requireScope("sys:permission:query");

        // 2. 查询权限记录并校验存在性
        SysPermission permission = permissionMapper.selectById(permissionId);
        return view(requirePermission(permission));
    }

    /**
     * 创建权限记录
     * 仅新增权限字典项，不自动授予任何角色；权限码唯一冲突时事务自动回滚。
     *
     * @param request 已校验的创建参数及默认状态
     * @return 回查数据库审计时间后的权限详情视图
     */
    @Override
    @Transactional
    @OperationLog(type = OperationLogType.CREATE, target = "sys:permission", permission = "sys:permission:create")
    public PermissionVO create(PermissionCreateDTO request) {
        // 1. 校验后台权限创建范围
        adminGuard.requireScope("sys:permission:create");

        // 2. 组装允许创建的权限字段
        SysPermission permission = SysPermission.builder()
                .permissionCode(request.getPermissionCode())
                .permissionName(request.getPermissionName())
                .module(request.getModule())
                .description(request.getDescription())
                .status(request.getStatus())
                .build();

        // 3. 保存权限并回查数据库生成的审计时间
        permissionMapper.insert(permission);
        SysPermission created = permissionMapper.selectById(permission.getPermissionId());
        return view(created);
    }

    /**
     * 更新权限基础资料
     * 仅修改名称、模块和描述，保留权限编码、启停状态及已有的角色和菜单关联。
     *
     * @param permissionId 目标权限 ID
     * @param request 允许更新的资料字段（不包含权限码）
     * @return 更新并回查后的权限详情视图
     */
    @Override
    @Transactional
    @OperationLog(type = OperationLogType.UPDATE, target = "sys:permission",
            permission = "sys:permission:update", targetIdArgument = 0)
    public PermissionVO update(long permissionId, PermissionUpdateDTO request) {
        // 1. 校验更新权限并确认目标记录存在
        adminGuard.requireScope("sys:permission:update");
        SysPermission permission = requirePermission(permissionMapper.selectById(permissionId));

        // 2. 只修改允许编辑的资料字段，保留状态、角色关联和菜单访问限制
        permission.setPermissionName(request.getPermissionName());
        permission.setModule(request.getModule());
        permission.setDescription(request.getDescription());
        permissionMapper.updatePermission(permission);

        // 3. 回查最新记录并返回视图
        SysPermission updated = permissionMapper.selectById(permissionId);
        return view(updated);
    }

    /**
     * 批量删除权限
     * 先加保护锁并逐一校验整批目标，清理角色授权后删除权限，最后检查有效管理员并撤销受影响用户会话。
     *
     * @param items 选中的权限 ID 字符串列表
     */
    @Override
    @Transactional
    @OperationLog(type = OperationLogType.BATCH_DELETE, target = "sys:permission", permission = "sys:permission:delete")
    public void deleteBatch(List<String> items) {
        // 1. 获取管理员保护锁并校验删除权限
        lockAdminGuard();
        adminGuard.requireScope("sys:permission:delete");

        // 2. 解析并排序目标 ID，收集所有关联的受影响用户
        List<Long> sorted = BatchUtils.ids(items);
        Set<Long> affected = new TreeSet<>();
        for (long permissionId : sorted) {
            affected.addAll(permissionMapper.userIds(permissionId));
        }

        // 3. 逐一核查整批权限是否存在且允许删除
        for (long permissionId : sorted) {
            SysPermission permission = requirePermission(permissionMapper.selectById(permissionId));
            requireDeletable(permission);
        }

        // 4. 先清理角色对该权限的授权关联，再删除权限记录
        for (long permissionId : sorted) {
            permissionMapper.deleteRoleGrants(permissionId);
            permissionMapper.deleteById(permissionId);
        }

        // 5. 确认变更后仍有有效管理员，再撤销受影响用户的全部会话
        requireRemainingAdmin();
        revoke(affected);
    }

    /**
     * 批量切换权限启停状态
     * 先校验整批目标存在性，仅更新状态变化项；涉及管理权限时按最终状态保护最后有效管理员，最后撤销受影响用户会话。
     *
     * @param items 选中的权限 ID 字符串列表
     * @param status 目标启用状态
     */
    @Override
    @Transactional
    @OperationLog(type = OperationLogType.BATCH_STATUS, target = "sys:permission", permission = "sys:permission:update")
    public void changeStatusBatch(List<String> items, int status) {
        // 1. 获取管理员保护锁并校验更新权限
        lockAdminGuard();
        adminGuard.requireScope("sys:permission:update");

        // 2. 解析目标 ID 并批量查询，确认全部记录均存在
        List<Long> sorted = BatchUtils.ids(items);
        List<SysPermission> rows = permissionMapper.selectByIds(sorted);
        BatchUtils.requireCount(sorted, rows.size(), MessageConstant.PERMISSION_NOT_FOUND);

        // 3. 只更新状态发生变化的权限，同时汇总受影响用户和是否涉及管理权限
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

        // 4. 管理权限发生变化时，按整批修改后的最终状态检查有效管理员人数
        if (protect) {
            requireRemainingAdmin();
        }

        // 5. 撤销受影响用户的会话并安排事务提交后失效授权缓存
        revoke(revoked);
    }

    /**
     * 检查变更后的有效管理员人数
     * 必须在管理员保护锁内调用，若系统将失去最后一名有效管理员则抛出冲突异常并回滚事务。
     */
    private void requireRemainingAdmin() {
        if (userMapper.effectiveAdminCount(AuthorizationProvider.ADMIN_PERMISSIONS) == 0) {
            throw new BusinessException(HttpStatus.CONFLICT.value(), ErrorCodeConstant.LAST_ADMIN, MessageConstant.LAST_ADMIN_REQUIRED);
        }
    }

    /**
     * 校验权限是否允许删除
     * 系统内置核心权限以及仍被菜单引用的权限均禁止删除，避免意外移除访问限制。
     *
     * @param permission 待删除的权限实体
     */
    private void requireDeletable(SysPermission permission) {
        // 1. 保护后台入口、内容、分类、互动、站点及文件等内置核心权限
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

        // 2. 检查是否仍被菜单引用，存在引用时拒绝删除
        if (permissionMapper.menuReferences(permission.getPermissionId()) != 0) {
            throw new BusinessException(HttpStatus.CONFLICT.value(), ErrorCodeConstant.RESOURCE_IN_USE, MessageConstant.PERMISSION_IN_USE);
        }
    }

    /**
     * 获取固定管理员角色的行级保护锁
     * 用于串行化可能影响管理员资格的并发写入，防止同时绕过最后有效管理员检查。
     */
    private void lockAdminGuard() {
        if (userMapper.lockAdminGuard() == null) {
            throw new BusinessException(HttpStatus.SERVICE_UNAVAILABLE.value(),
                    ErrorCodeConstant.SERVICE_UNAVAILABLE, MessageConstant.ADMIN_ROLE_NOT_INITIALIZED);
        }
    }

    /**
     * 撤销受影响用户的全部登录会话，并注册事务提交后的授权缓存清理
     * 若 Redis 撤销会话失败则直接抛出异常，使外层数据库事务整体回滚。
     *
     * @param affected 已去重的受影响用户 ID 集合
     */
    private void revoke(Collection<Long> affected) {
        for (long userId : affected) {
            sessionUtils.revokeAll(userId);
        }
        authorizationService.evictAfterCommit(affected);
    }

    /**
     * 校验权限记录是否存在
     * 调用前须先完成操作权限校验，禁用状态的权限同样视为存在。
     *
     * @param permission 数据库查询得到的权限实体
     * @return 确认存在的权限实体，不存在时抛出 404 业务异常
     */
    private SysPermission requirePermission(SysPermission permission) {
        if (permission == null) {
            throw new BusinessException(HttpStatus.NOT_FOUND.value(), ErrorCodeConstant.NOT_FOUND, MessageConstant.PERMISSION_NOT_FOUND);
        }
        return permission;
    }

    /**
     * 将权限实体转换为对外展示视图
     * 只输出允许展示的权限资料及数据库维护的 UTC 审计时间。
     *
     * @param permission 已确认存在的权限实体
     * @return 权限视图对象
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
