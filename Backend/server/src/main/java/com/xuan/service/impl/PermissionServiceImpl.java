package com.xuan.service.impl;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.xuan.annotation.OperationLog;
import com.xuan.cache.UserAuthCache;
import com.xuan.constant.AccessManagementMessages;
import com.xuan.constant.ErrorCode;
import com.xuan.constant.PermissionCodes;
import com.xuan.dto.BatchItemDTO;
import com.xuan.dto.PermissionCreateDTO;
import com.xuan.dto.PermissionQueryDTO;
import com.xuan.dto.PermissionUpdateDTO;
import com.xuan.entity.SysPermission;
import com.xuan.enumeration.OperationLogType;
import com.xuan.exception.BusinessException;
import com.xuan.mapper.PermissionMapper;
import com.xuan.mapper.UserMapper;
import com.xuan.result.PageResult;
import com.xuan.security.AuthorizationProvider;
import com.xuan.service.IPermissionService;
import com.xuan.service.IUserService;
import com.xuan.session.SessionManager;
import com.xuan.utils.BatchUtils;
import com.xuan.utils.IdUtils;
import com.xuan.utils.RevisionUtils;
import com.xuan.utils.TokenUtils;
import com.xuan.vo.BatchVersionsVO;
import com.xuan.vo.PermissionProfileVO;
import com.xuan.vo.PermissionVO;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * 权限字典服务实现类，管理权限资料、启停和删除。
 * 先拿管理员保护锁，再按 ID 升序锁用户，最后锁权限并复核操作权限。
 * 删除或启停权限时检查有效管理员，Redis 撤销会话失败则回滚数据库事务。
 */
@Service
@RequiredArgsConstructor
public class PermissionServiceImpl extends ServiceImpl<PermissionMapper, SysPermission> implements IPermissionService {

    private final PermissionMapper permissionMapper;
    private final UserMapper userMapper;
    private final IUserService userService;
    private final AuthorizationProvider authorizationProvider;
    private final UserAuthCache userAuthCache;
    private final SessionManager sessionManager;
    private final JsonMapper jsonMapper;

    /**
     * 分页查询权限，在同一个只读事务中先检查后台入口和查询权限，列表和总数使用相同条件。
     *
     * @param query 已校验的分页、字面关键词、模块和状态
     * @return 权限 ID 升序分页，无逐条版本；SELF 不缩小全局字典
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PageResult<PermissionVO> listPermissions(PermissionQueryDTO query) {
        requireAdmin("sys:permission:query");
        Page<SysPermission> page = new Page<>(query.getPage(), query.getPageSize());
        IPage<SysPermission> result = permissionMapper.permissionPage(page, query);
        IPage<PermissionVO> views = result.convert(this::view);
        return PageResult.from(views);
    }

    /**
     * 根据 ID 查询权限详情及版本，在同一个只读事务中先检查权限，禁用的权限也能查。
     *
     * @param permissionId 全局权限 ID
     * @return 详情及带引号版本，不存在返回 404
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PermissionProfileVO detail(long permissionId) {
        requireAdmin("sys:permission:query");
        SysPermission permission = permissionMapper.selectById(permissionId);
        requirePermission(permission);
        return profile(permission);
    }

    /**
     * 创建权限，不自动授予任何角色。
     *
     * @param request 已校验的创建资料及默认值
     * @return 回查数据库审计时间后的字典项；唯一冲突使事务回滚
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @OperationLog(type = OperationLogType.CREATE, target = "sys:permission", permission = "sys:permission:create")
    public PermissionVO create(PermissionCreateDTO request) {
        // 1. 先拿保护锁和操作者锁，等锁后再查创建权限。
        lockUsers(null, "sys:permission:create");

        // 2. 只填写允许创建的权限字段。
        SysPermission permission = SysPermission.builder()
                .permissionCode(request.getPermissionCode())
                .permissionName(request.getPermissionName())
                .module(request.getModule())
                .description(request.getDescription())
                .status(request.getStatus())
                .build();

        // 3. 保存权限并回查数据库生成的时间。
        permissionMapper.insert(permission);
        SysPermission created = permissionMapper.selectById(permission.getPermissionId());
        return view(created);
    }

    /**
     * 更新权限资料，保留权限编码、状态和已有的角色及菜单关联。
     *
     * @param permissionId 目标权限
     * @param request 全部允许字段，不接受权限码
     * @param revision 详情业务版本；缺失、格式错误、过期分别返回 428、400、412
     * @return 新资料和版本；不修改状态或授权关联，写入失败整笔回滚
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @OperationLog(type = OperationLogType.UPDATE, target = "sys:permission", permission = "sys:permission:update", targetIdArgument
            = 0)
    public PermissionProfileVO update(long permissionId, PermissionUpdateDTO request, String revision) {
        // 1. 锁内重查原会话、启用身份、后台和业务权限、版本，不能拿等待前的授权继续写。
        lockUsers(permissionId, "sys:permission:update");
        SysPermission permission = permissionMapper.lockById(permissionId);
        requireAdmin("sys:permission:update");
        permission = requirePermission(permission);
        checkRevision(permission, revision);

        // 2. 只修改资料，保留状态、角色关联和菜单访问限制。
        permission.setPermissionName(request.getPermissionName());
        permission.setModule(request.getModule());
        permission.setDescription(request.getDescription());
        permissionMapper.updatePermission(permission);
        SysPermission updated = permissionMapper.selectById(permissionId);
        return profile(updated);
    }

    /**
     * 批量删除权限，先检查整批目标，删除后撤销所有受影响用户的会话。
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @OperationLog(type = OperationLogType.BATCH_DELETE, target = "sys:permission", permission = "sys:permission:delete")
    public void deleteBatch(List<BatchItemDTO> items) {
        // 1. 锁定管理员保护检查点并检查删除权限，汇总全部受影响用户后按 ID 升序加锁。
        if (userMapper.lockAdminGuard() == null) {
            throw new BusinessException(HttpStatus.SERVICE_UNAVAILABLE.value(),
                    ErrorCode.SERVICE_UNAVAILABLE, AccessManagementMessages.ADMIN_ROLE_NOT_INITIALIZED);
        }
        requireAdmin("sys:permission:delete");
        List<BatchItemDTO> sorted = BatchUtils.sorted(items);
        Set<Long> affected = new TreeSet<>();
        for (BatchItemDTO item : sorted) {
            long permissionId = IdUtils.parse(item.getId());
            affected.addAll(permissionMapper.userIds(permissionId));
        }
        Set<Long> lockedUsers = new TreeSet<>(affected);
        lockedUsers.add(sessionManager.currentUserId());
        for (long id : lockedUsers) {
            userMapper.lockById(id);
        }

        // 2. 逐条锁定权限，复核版本、内置权限保护与菜单引用。
        for (BatchItemDTO item : sorted) {
            long permissionId = IdUtils.parse(item.getId());
            String revision = item.getRevision();
            SysPermission permission = permissionMapper.lockById(permissionId);
            requireAdmin("sys:permission:delete");
            permission = requirePermission(permission);
            checkRevision(permission, revision);

            // 2.1 内置权限由系统使用，不能随角色授权一起删除。
            if (AuthorizationProvider.ADMIN_PERMISSIONS.contains(permission.getPermissionCode())
                    || AuthorizationProvider.ARTICLE_PERMISSIONS.contains(permission.getPermissionCode())
                    || AuthorizationProvider.TAXONOMY_PERMISSIONS.contains(permission.getPermissionCode())
                    || AuthorizationProvider.INTERACTION_PERMISSIONS.contains(permission.getPermissionCode())
                    || AuthorizationProvider.SITE_PERMISSIONS.contains(permission.getPermissionCode())
                    || AuthorizationProvider.FILE_PERMISSIONS.contains(permission.getPermissionCode())
                    || AuthorizationProvider.EXTENDED_PERMISSIONS.contains(permission.getPermissionCode())) {
                throw new BusinessException(HttpStatus.CONFLICT.value(), ErrorCode.STATE_CONFLICT, AccessManagementMessages.BUILT_IN_PERMISSION_CANNOT_DELETE);
            }

            // 2.2 菜单仍依赖该权限时，不能清掉访问限制后继续删除。
            if (permissionMapper.menuReferences(permissionId) != 0) {
                throw new BusinessException(HttpStatus.CONFLICT.value(), ErrorCode.RESOURCE_IN_USE, AccessManagementMessages.PERMISSION_IN_USE);
            }
        }

        // 3. 先清理角色对该权限的授权，再删权限。
        for (BatchItemDTO item : sorted) {
            long permissionId = IdUtils.parse(item.getId());
            permissionMapper.deleteRoleGrants(permissionId);
            permissionMapper.deleteById(permissionId);
        }

        // 4. 确认还有有效管理员，再撤销受影响用户的会话。
        if (userMapper.effectiveAdminCount(AuthorizationProvider.ADMIN_PERMISSIONS) == 0) {
            throw new BusinessException(HttpStatus.CONFLICT.value(), ErrorCode.LAST_ADMIN, AccessManagementMessages.LAST_ADMIN_REQUIRED);
        }
        revoke(new ArrayList<>(affected));
    }

    /**
     * 批量切换状态，先检查整批目标，再按最终状态保护管理员，最后撤销受影响用户会话。
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @OperationLog(type = OperationLogType.BATCH_STATUS, target = "sys:permission", permission = "sys:permission:update")
    public BatchVersionsVO changeStatusBatch(List<BatchItemDTO> items, int status) {
        // 1. 先拿管理员保护锁，按 ID 升序锁操作者和所有关联用户。
        if (userMapper.lockAdminGuard() == null) {
            throw new BusinessException(HttpStatus.SERVICE_UNAVAILABLE.value(),
                    ErrorCode.SERVICE_UNAVAILABLE, AccessManagementMessages.ADMIN_ROLE_NOT_INITIALIZED);
        }
        requireAdmin("sys:permission:update");
        List<BatchItemDTO> sorted = BatchUtils.sorted(items);
        Map<Long, List<Long>> related = new HashMap<>();
        Set<Long> lockedUsers = new TreeSet<>();
        lockedUsers.add(sessionManager.currentUserId());
        for (BatchItemDTO item : sorted) {
            long id = IdUtils.parse(item.getId());
            List<Long> userIds = permissionMapper.userIds(id);
            related.put(id, userIds);
            lockedUsers.addAll(userIds);
        }
        for (long userId : lockedUsers) {
            userMapper.lockById(userId);
        }

        // 2. 按 ID 升序锁权限，每次等锁后复核操作权限和版本。
        List<SysPermission> rows = new ArrayList<>();
        for (BatchItemDTO item : sorted) {
            SysPermission row = permissionMapper.lockById(IdUtils.parse(item.getId()));
            requireAdmin("sys:permission:update");
            row = requirePermission(row);
            checkRevision(row, item.getRevision());
            rows.add(row);
        }

        // 3. 只更新状态变化的权限，汇总需要撤销会话的用户。
        Set<Long> revoked = new TreeSet<>();
        Map<Long, String> versions = new HashMap<>();
        boolean protect = false;
        for (SysPermission row : rows) {
            long id = row.getPermissionId();
            if (row.getStatus() != status) {
                permissionMapper.updateStatus(id, status);
                row.setStatus(status);
                revoked.addAll(related.get(id));
                protect |= AuthorizationProvider.ADMIN_PERMISSIONS.contains(row.getPermissionCode());
            }
            versions.put(id, profile(row).getRevision());
        }

        // 4. 管理权限发生变化时，按整批修改后的结果检查有效管理员。
        if (protect && userMapper.effectiveAdminCount(AuthorizationProvider.ADMIN_PERMISSIONS) == 0) {
            throw new BusinessException(HttpStatus.CONFLICT.value(), ErrorCode.LAST_ADMIN, AccessManagementMessages.LAST_ADMIN_REQUIRED);
        }

        // 5. 撤销受影响用户的会话，按请求顺序返回版本。
        revoke(new ArrayList<>(revoked));
        return BatchUtils.versions(items, versions);
    }

    /**
     * 实时查启用账号、原 Token、后台入口和本次业务权限。
     *
     * @param permission 当前 sys:permission 操作权限，SELF 对全局字典不区分本人记录
     */
    private void requireAdmin(String permission) {
        long actor = userService.requireCurrent();
        sessionManager.requireActive(sessionManager.currentToken(), actor);
        authorizationProvider.requireScope(actor, PermissionCodes.ADMIN_ACCESS);
        authorizationProvider.requireScope(actor, permission);
    }

    /**
     * 写事务先拿固定保护锁，再升序锁操作者及全部关联用户，最后重查身份和权限。
     *
     * @param permissionId 目标权限，创建时为 null，仅锁操作者
     * @param permission 当前操作权限
     * @return 全部受影响用户，包含禁用角色和禁用用户，多角色关联去重
     */
    private List<Long> lockUsers(Long permissionId, String permission) {
        if (userMapper.lockAdminGuard() == null) {
            throw new BusinessException(HttpStatus.SERVICE_UNAVAILABLE.value(),
                    ErrorCode.SERVICE_UNAVAILABLE, AccessManagementMessages.ADMIN_ROLE_NOT_INITIALIZED);
        }
        List<Long> affected = permissionId == null ? List.of() : permissionMapper.userIds(permissionId);
        Set<Long> ids = new TreeSet<>(affected);
        ids.add(sessionManager.currentUserId());
        for (long id : ids) {
            userMapper.lockById(id);
        }
        requireAdmin(permission);
        return affected;
    }

    /**
     * 全部目标用户锁到后再撤销会话，并在事务提交后失效这些用户的授权缓存。
     *
     * @param affected 已去重的关联用户；Redis 失败直接抛出使数据库事务回滚
     */
    private void revoke(List<Long> affected) {
        for (long userId : affected) {
            sessionManager.revokeAll(userId);
        }
        userAuthCache.evictAfterCommit(affected);
    }

    /**
     * 检查权限记录是否存在，先校验操作权限，禁用记录也能查。
     *
     * @param permission 数据库查询结果
     * @return 存在的实体；不存在抛出 404
     */
    private SysPermission requirePermission(SysPermission permission) {
        if (permission == null) {
            throw new BusinessException(HttpStatus.NOT_FOUND.value(), ErrorCode.NOT_FOUND, AccessManagementMessages.PERMISSION_NOT_FOUND);
        }
        return permission;
    }

    /**
     * 拿到权限行锁后先查单个带引号版本，再写入、查状态限制或撤销会话。
     *
     * @param permission 当前锁定实体
     * @param revision 客户端详情版本，拒绝通配符和多个版本
     */
    private void checkRevision(SysPermission permission, String revision) {
        RevisionUtils.check(profile(permission).getRevision(), revision, AccessManagementMessages.PERMISSION_REVISION_CONFLICT);
    }

    /**
     * 同一个只读事务或加锁事务中按固定顺序生成业务版本，时间字段不参与。
     *
     * @param permission 当前实体，编码固定，资料及状态均参与摘要
     * @return 约定资料及带引号的 SHA-256 版本
     */
    private PermissionProfileVO profile(SysPermission permission) {
        PermissionVO value = view(permission);
        String canonical = jsonMapper.writeValueAsString(Arrays.asList(value.getPermissionId(), value.getPermissionCode(),
                value.getPermissionName(), value.getModule(), value.getDescription(), value.getStatus()));
        return PermissionProfileVO.builder()
                .permission(value)
                .revision("\"" + TokenUtils.digest(canonical) + "\"")
                .build();
    }

    /**
     * 只返回允许展示的权限资料，调用方要在同一个只读事务或行锁内读取。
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
