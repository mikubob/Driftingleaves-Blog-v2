package com.xuan.service.impl;

import cn.hutool.core.collection.CollUtil;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.xuan.annotation.OperationLog;
import com.xuan.cache.UserAuthCache;
import com.xuan.constant.AccessManagementMessages;
import com.xuan.constant.BuiltInRole;
import com.xuan.constant.CacheNames;
import com.xuan.constant.EnabledStatus;
import com.xuan.constant.ErrorCode;
import com.xuan.constant.MenuType;
import com.xuan.constant.PermissionCodes;
import com.xuan.dto.BatchItemDTO;
import com.xuan.dto.RoleCreateDTO;
import com.xuan.dto.RoleGrantDTO;
import com.xuan.dto.RoleQueryDTO;
import com.xuan.dto.RoleUpdateDTO;
import com.xuan.entity.SysMenu;
import com.xuan.entity.SysRole;
import com.xuan.enumeration.OperationLogType;
import com.xuan.exception.BusinessException;
import com.xuan.mapper.RoleMapper;
import com.xuan.mapper.UserMapper;
import com.xuan.result.PageResult;
import com.xuan.security.AuthorizationProvider;
import com.xuan.service.IRoleService;
import com.xuan.service.IUserService;
import com.xuan.session.SessionManager;
import com.xuan.utils.BatchUtils;
import com.xuan.utils.IdUtils;
import com.xuan.utils.RevisionUtils;
import com.xuan.utils.TokenUtils;
import com.xuan.vo.BatchVersionsVO;
import com.xuan.vo.RoleProfileVO;
import com.xuan.vo.RoleVO;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * 角色服务实现类，管理角色资料、权限和菜单授权。
 * 先拿管理员保护锁，再按 ID 升序锁用户，最后锁目标角色并复核权限。
 * 授权变更后检查有效管理员，Redis 撤销会话失败时回滚数据库事务。
 */
@Service
@RequiredArgsConstructor
public class RoleServiceImpl extends ServiceImpl<RoleMapper, SysRole> implements IRoleService {

    private final RoleMapper roleMapper;
    private final UserMapper userMapper;
    private final IUserService userService;
    private final AuthorizationProvider authorizationProvider;
    private final UserAuthCache userAuthCache;
    private final SessionManager sessionManager;
    private final JsonMapper jsonMapper;

    /**
     * 分页查询角色，在同一个只读事务中先检查后台入口和查询权限，确保总数、全部关联和返回资料一致。
     *
     * @param query 已校验的页码、页大小、字面关键词和状态
     * @return 按角色 ID 升序的分页，不提供逐条版本
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PageResult<RoleVO> listRoles(RoleQueryDTO query) {
        requireAdmin("sys:role:query");
        Page<SysRole> page = new Page<>(query.getPage(), query.getPageSize());
        IPage<SysRole> result = roleMapper.rolePage(page, query);
        IPage<RoleVO> views = result.convert(this::view);
        return PageResult.from(views);
    }

    /**
     * 根据 ID 查询角色详情，在同一个只读事务中读取全部权限和菜单，禁用的关联也参与版本计算。
     *
     * @param roleId 全局目标角色 ID
     * @return 角色详情及带引号版本，不存在时在权限检查后返回 404
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public RoleProfileVO detail(long roleId) {
        requireAdmin("sys:role:query");
        SysRole role = roleMapper.selectById(roleId);
        requireRole(role);
        return profile(role);
    }

    /**
     * 创建角色，初始权限和菜单均为空。
     *
     * @param request 已校验的创建字段，默认值由入口模型确定
     * @return 回查数据库审计时间后的角色；编码冲突回滚，不分配任何权限和菜单
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @OperationLog(type = OperationLogType.CREATE, target = "sys:role", permission = "sys:role:create")
    public RoleVO create(RoleCreateDTO request) {
        // 1. 先拿保护锁和操作者锁，等锁后再查创建权限。
        lockUsers(null, "sys:role:create");

        // 2. 只填写允许创建的角色字段。
        SysRole role = SysRole.builder()
                .roleCode(request.getRoleCode())
                .roleName(request.getRoleName())
                .description(request.getDescription())
                .dataScope(request.getDataScope())
                .status(request.getStatus())
                .build();

        // 3. 保存角色并回查数据库生成的时间，授权由单独的操作完成。
        roleMapper.insert(role);
        SysRole created = roleMapper.selectById(role.getRoleId());
        return view(created);
    }

    /**
     * 更新角色资料，数据范围改变时撤销关联用户的全部会话。
     *
     * @param roleId 目标角色
     * @param request 完整资料，编码不可修改
     * @param revision 详情整体版本；缺失、格式错误和过期分别返回 428、400、412
     * @return 更新资料和版本；最后管理员保护或 Redis 失败时整笔回滚
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @OperationLog(type = OperationLogType.UPDATE, target = "sys:role", permission = "sys:role:update", targetIdArgument = 0)
    public RoleProfileVO update(long roleId, RoleUpdateDTO request, String revision) {
        // 1. 先锁受影响用户，再锁角色；锁内重查当前身份、后台和业务权限、版本。
        List<Long> affected = lockUsers(roleId, "sys:role:update");
        SysRole role = roleMapper.lockById(roleId);
        requireAdmin("sys:role:update");
        role = requireRole(role);
        checkRevision(role, revision);
        boolean changed = !role.getDataScope().equals(request.getDataScope());

        // 2. 完整替换允许修改的字段，角色码和全部授权关联保留。
        role.setRoleName(request.getRoleName());
        role.setDescription(request.getDescription());
        role.setDataScope(request.getDataScope());
        roleMapper.updateRole(role);
        if (changed) {
            // 3. 先确认修改后仍有有效管理员，再撤销所有关联用户会话，失败就不能提交。
            protectAdmin(roleId);
            revoke(affected);
        }
        SysRole updated = roleMapper.selectById(roleId);
        return profile(updated);
    }

    /**
     * 在同一事务内替换角色权限和菜单，自动补齐上级菜单。
     *
     * @param roleId 目标角色
     * @param request 不重复的明确权限及菜单集合，空数组清空
     * @param revision 角色资料与授权共用的版本
     * @return 含最终祖先集合的新资料和版本；任一校验、保护或撤销失败整笔回滚
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @OperationLog(type = OperationLogType.GRANT, target = "sys:role", permission = "sys:role:grant", targetIdArgument = 0)
    public RoleProfileVO grants(long roleId, RoleGrantDTO request, String revision) {
        // 1. 固定保护锁、升序用户锁之后再锁角色，重新检查身份和整体版本。
        List<Long> affected = lockUsers(roleId, "sys:role:grant");
        SysRole role = roleMapper.lockById(roleId);
        requireAdmin("sys:role:grant");
        role = requireRole(role);
        checkRevision(role, revision);

        // 2. 按 ID 升序锁定所选权限，缺失或禁用的权限不能授予角色。
        List<Long> permissions = request.getPermissionIds().stream().sorted().toList();
        if (CollUtil.isNotEmpty(permissions)) {
            List<Long> enabledIds = roleMapper.lockEnabledPermissions(permissions);
            if (enabledIds.size() != permissions.size()) {
                throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCode.VALIDATION_ERROR, AccessManagementMessages.INVALID_PERMISSION_IDS);
            }
        }

        // 3. 补齐上级菜单，检查页面和按钮所需的权限是否都在本次授权中。
        List<Long> menus = completeMenus(request.getMenuIds(), new HashSet<>(permissions));

        // 权限行锁也可能等待，拿齐锁后再确认原 Token 和本次授权权限。
        requireAdmin("sys:role:grant");

        // 4. 只有最终授权集合发生变化时才替换两张关联表。
        if (!permissions.equals(roleMapper.permissionIds(roleId)) || !menus.equals(roleMapper.menuIds(roleId))) {
            roleMapper.deletePermissions(roleId);
            roleMapper.deleteMenus(roleId);
            if (CollUtil.isNotEmpty(permissions)) {
                roleMapper.insertPermissions(roleId, permissions);
            }
            if (CollUtil.isNotEmpty(menus)) {
                roleMapper.insertMenus(roleId, menus);
            }

            // 5. 确认仍有有效管理员，再撤销关联用户的会话，撤销失败则回滚授权。
            protectAdmin(roleId);
            revoke(affected);
        }
        return profile(role);
    }

    /**
     * 批量删除角色，先检查整批目标，删除后撤销所有受影响用户的会话。
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @OperationLog(type = OperationLogType.BATCH_DELETE, target = "sys:role", permission = "sys:role:delete")
    public void deleteBatch(List<BatchItemDTO> items) {
        // 1. 锁定管理员保护检查点并检查删除权限，按 ID 升序锁定全部受影响用户。
        if (userMapper.lockAdminGuard() == null) {
            throw new BusinessException(HttpStatus.SERVICE_UNAVAILABLE.value(),
                    ErrorCode.SERVICE_UNAVAILABLE, AccessManagementMessages.ADMIN_ROLE_NOT_INITIALIZED);
        }
        requireAdmin("sys:role:delete");
        List<BatchItemDTO> sorted = BatchUtils.sorted(items);
        Set<Long> affected = new TreeSet<>();
        for (BatchItemDTO item : sorted) {
            long roleId = IdUtils.parse(item.getId());
            affected.addAll(roleMapper.userIds(roleId));
        }
        Set<Long> lockedUsers = new TreeSet<>(affected);
        lockedUsers.add(sessionManager.currentUserId());
        for (long id : lockedUsers) {
            userMapper.lockById(id);
        }

        // 2. 逐条锁定目标角色，复核版本并禁止删除内置角色。
        for (BatchItemDTO item : sorted) {
            long roleId = IdUtils.parse(item.getId());
            String revision = item.getRevision();
            SysRole role = roleMapper.lockById(roleId);
            requireAdmin("sys:role:delete");
            role = requireRole(role);
            checkRevision(role, revision);
            if (Set.of(BuiltInRole.ADMIN, BuiltInRole.AUTHOR, BuiltInRole.MEMBER).contains(role.getRoleCode())) {
                throw new BusinessException(HttpStatus.CONFLICT.value(), ErrorCode.STATE_CONFLICT, AccessManagementMessages.BUILT_IN_ROLE_CANNOT_DELETE);
            }
        }

        // 3. 先清理用户角色、角色权限和角色菜单关联，再删角色。
        for (BatchItemDTO item : sorted) {
            long roleId = IdUtils.parse(item.getId());
            roleMapper.deleteUserRoles(roleId);
            roleMapper.deletePermissions(roleId);
            roleMapper.deleteMenus(roleId);
            roleMapper.deleteById(roleId);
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
    @CacheEvict(cacheNames = {CacheNames.COMMENTS, CacheNames.MESSAGES}, allEntries = true)
    @OperationLog(type = OperationLogType.BATCH_STATUS, target = "sys:role", permission = "sys:role:update")
    public BatchVersionsVO changeStatusBatch(List<BatchItemDTO> items, int status) {
        // 1. 先拿管理员保护锁，按 ID 升序锁操作者和所有关联用户。
        if (userMapper.lockAdminGuard() == null) {
            throw new BusinessException(HttpStatus.SERVICE_UNAVAILABLE.value(),
                    ErrorCode.SERVICE_UNAVAILABLE, AccessManagementMessages.ADMIN_ROLE_NOT_INITIALIZED);
        }
        requireAdmin("sys:role:update");
        List<BatchItemDTO> sorted = BatchUtils.sorted(items);
        Map<Long, List<Long>> related = new HashMap<>();
        Set<Long> lockedUsers = new TreeSet<>();
        lockedUsers.add(sessionManager.currentUserId());
        for (BatchItemDTO item : sorted) {
            long id = IdUtils.parse(item.getId());
            List<Long> userIds = roleMapper.userIds(id);
            related.put(id, userIds);
            lockedUsers.addAll(userIds);
        }
        for (long userId : lockedUsers) {
            userMapper.lockById(userId);
        }

        // 2. 按 ID 升序锁角色，每次等锁后复核操作权限和版本。
        List<SysRole> rows = new ArrayList<>();
        for (BatchItemDTO item : sorted) {
            SysRole row = roleMapper.lockById(IdUtils.parse(item.getId()));
            requireAdmin("sys:role:update");
            row = requireRole(row);
            checkRevision(row, item.getRevision());
            rows.add(row);
        }

        // 3. 只更新状态变化的角色，汇总需要撤销会话的用户。
        Set<Long> changed = new TreeSet<>();
        Set<Long> revoked = new TreeSet<>();
        Map<Long, String> versions = new HashMap<>();
        for (SysRole row : rows) {
            long id = row.getRoleId();
            if (row.getStatus() != status) {
                roleMapper.updateStatus(id, status);
                row.setStatus(status);
                changed.add(id);
                revoked.addAll(related.get(id));
            }
            versions.put(id, profile(row).getRevision());
        }

        // 4. 管理员角色状态改变时，按整批修改后的结果检查有效管理员。
        if (changed.contains(BuiltInRole.ADMIN_ID) && userMapper.effectiveAdminCount(AuthorizationProvider.ADMIN_PERMISSIONS) == 0) {
            throw new BusinessException(HttpStatus.CONFLICT.value(), ErrorCode.LAST_ADMIN, AccessManagementMessages.LAST_ADMIN_REQUIRED);
        }

        // 5. 撤销受影响用户的会话，按请求顺序返回版本。
        revoke(new ArrayList<>(revoked));
        return BatchUtils.versions(items, versions);
    }

    /**
     * 按数据库当前身份、会话、后台入口和业务权限检查角色操作。
     *
     * @param permission 具体 sys:role 操作权限；SELF 不限制全局资源
     */
    private void requireAdmin(String permission) {
        long actor = userService.requireCurrent();
        sessionManager.requireActive(sessionManager.currentToken(), actor);
        authorizationProvider.requireScope(actor, PermissionCodes.ADMIN_ACCESS);
        authorizationProvider.requireScope(actor, permission);
    }

    /**
     * 写事务先拿固定保护锁，再升序锁关联用户和操作者，最后重查身份和权限。
     *
     * @param roleId 目标角色；创建时为 null，只锁操作者
     * @param permission 当前操作权限
     * @return 全部关联用户 ID，包含禁用用户，供提交前撤销所有会话
     */
    private List<Long> lockUsers(Long roleId, String permission) {
        if (userMapper.lockAdminGuard() == null) {
            throw new BusinessException(HttpStatus.SERVICE_UNAVAILABLE.value(),
                    ErrorCode.SERVICE_UNAVAILABLE, AccessManagementMessages.ADMIN_ROLE_NOT_INITIALIZED);
        }
        List<Long> affected = roleId == null ? List.of() : roleMapper.userIds(roleId);
        Set<Long> ids = new TreeSet<>(affected);
        ids.add(sessionManager.currentUserId());
        for (long id : ids) {
            userMapper.lockById(id);
        }
        requireAdmin(permission);
        return affected;
    }

    /**
     * 补齐上级菜单，持有结构锁时逐个检查启用状态、循环、父类型和实际授予的权限。
     *
     * @param selected 已校验的格式的菜单 ID 集合
     * @param permissions 本次明确选择且已确认启用的权限，不隐式增加
     * @return 去重并升序的最终菜单集合；任一节点或祖先无效则拒绝全部保存
     */
    private List<Long> completeMenus(List<Long> selected, Set<Long> permissions) {
        Map<Long, SysMenu> nodes = new HashMap<>();
        if (CollUtil.isEmpty(selected)) {
            return List.of();
        }
        roleMapper.allMenus().forEach(node -> nodes.put(node.getMenuId(), node));
        Set<Long> result = new TreeSet<>();
        for (long id : selected) {
            Set<Long> chain = new HashSet<>();
            SysMenu node = nodes.get(id);
            while (true) {
                if (node == null || node.getStatus() != EnabledStatus.ENABLED || !chain.add(node.getMenuId())
                        || (!MenuType.DIRECTORY.equals(node.getMenuType()) && !permissions.contains(node.getPermissionId()))) {
                    throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCode.VALIDATION_ERROR, AccessManagementMessages.INVALID_MENU_PERMISSIONS);
                }
                result.add(node.getMenuId());
                if (node.getParentId() == null) {
                    if (MenuType.BUTTON.equals(node.getMenuType())) {
                        throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCode.VALIDATION_ERROR, AccessManagementMessages.BUTTON_REQUIRES_PAGE);
                    }
                    break;
                }
                SysMenu parent = nodes.get(node.getParentId());
                String parentType = MenuType.BUTTON.equals(node.getMenuType()) ? MenuType.MENU : MenuType.DIRECTORY;
                if (parent == null || !parentType.equals(parent.getMenuType())) {
                    throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCode.VALIDATION_ERROR, AccessManagementMessages.INVALID_MENU_ANCESTOR);
                }
                node = parent;
            }
        }
        return List.copyOf(result);
    }

    /**
     * 固定保护锁内检查修改后的 admin 角色和系统管理权限，确保仍有有效管理员。
     *
     * @param roleId 已修改角色；其他角色不影响固定 admin 条件
     * @throws BusinessException 最后管理员将失效，数据库写入必须回滚
     */
    private void protectAdmin(long roleId) {
        if (roleId == 1 && userMapper.effectiveAdminCount(AuthorizationProvider.ADMIN_PERMISSIONS) == 0) {
            throw new BusinessException(HttpStatus.CONFLICT.value(), ErrorCode.LAST_ADMIN, AccessManagementMessages.LAST_ADMIN_REQUIRED);
        }
    }

    /**
     * 锁住全部目标用户后逐个撤销所有会话，并在事务提交后失效这些用户的授权缓存。
     *
     * @param affected 已锁定的关联用户；Redis 任一失败直接抛出以回滚数据库
     */
    private void revoke(List<Long> affected) {
        for (long userId : affected) {
            sessionManager.revokeAll(userId);
        }
        userAuthCache.evictAfterCommit(affected);
    }

    /**
     * 检查角色是否存在，禁用角色也允许查询。
     *
     * @param role 当前查询结果
     * @return 存在的角色实体
     */
    private SysRole requireRole(SysRole role) {
        if (role == null) {
            throw new BusinessException(HttpStatus.NOT_FOUND.value(), ErrorCode.NOT_FOUND, AccessManagementMessages.ROLE_NOT_FOUND);
        }
        return role;
    }

    /**
     * 拿到角色锁后先查整体版本，再查状态、写关联或撤销会话。
     *
     * @param role 当前已锁定角色
     * @param revision 客户端原样携带的单个带引号版本
     */
    private void checkRevision(SysRole role, String revision) {
        RevisionUtils.check(profile(role).getRevision(), revision, AccessManagementMessages.ROLE_REVISION_CONFLICT);
    }

    /**
     * 同一个只读事务或加锁事务中取资料并按固定顺序计算整体版本，不包含时间字段。
     *
     * @param role 当前角色实体
     * @return 角色资料与带引号 SHA-256 版本，权限或菜单变化也会改变摘要
     */
    private RoleProfileVO profile(SysRole role) {
        RoleVO value = view(role);
        String canonical = jsonMapper.writeValueAsString(Arrays.asList(value.getRoleId(), value.getRoleCode(), value.getRoleName(),
                value.getDescription(), value.getDataScope(), value.getStatus(), value.getPermissionIds(), value.getMenuIds()));
        return RoleProfileVO.builder()
                .role(value)
                .revision("\"" + TokenUtils.digest(canonical) + "\"")
                .build();
    }

    /**
     * 返回角色资料和排序后的完整关联，禁用项也保留；调用方要在同一个只读事务或行锁内读取。
     *
     * @param role 当前角色实体
     * @return 对外约定的角色字段
     */
    private RoleVO view(SysRole role) {
        return RoleVO.builder()
                .roleId(role.getRoleId())
                .roleCode(role.getRoleCode())
                .roleName(role.getRoleName())
                .description(role.getDescription())
                .dataScope(role.getDataScope())
                .status(role.getStatus())
                .createTime(role.getCreateTime())
                .updateTime(role.getUpdateTime())
                .permissionIds(roleMapper.permissionIds(role.getRoleId()))
                .menuIds(roleMapper.menuIds(role.getRoleId()))
                .build();
    }
}
