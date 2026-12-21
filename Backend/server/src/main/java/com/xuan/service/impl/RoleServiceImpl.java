package com.xuan.service.impl;

import cn.hutool.core.collection.CollUtil;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.xuan.annotation.OperationLog;
import com.xuan.constant.AuthConstant;
import com.xuan.constant.CacheConstant;
import com.xuan.constant.ErrorCodeConstant;
import com.xuan.constant.MessageConstant;
import com.xuan.constant.StatusConstant;
import com.xuan.dto.KeywordStatusQueryDTO;
import com.xuan.dto.RoleCreateDTO;
import com.xuan.dto.RoleGrantDTO;
import com.xuan.dto.RoleUpdateDTO;
import com.xuan.entity.SysMenu;
import com.xuan.entity.SysRole;
import com.xuan.enumeration.OperationLogType;
import com.xuan.exception.BusinessException;
import com.xuan.handler.AdminGuard;
import com.xuan.handler.AuthorizationProvider;
import com.xuan.mapper.RoleMapper;
import com.xuan.mapper.UserMapper;
import com.xuan.result.PageResult;
import com.xuan.service.IRoleService;
import com.xuan.utils.BatchUtils;
import com.xuan.utils.SessionUtils;
import com.xuan.vo.RoleVO;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * 角色服务实现类，管理角色资料、权限和菜单授权。
 * 可能影响管理员资格的变更须先获取保护锁。
 * 授权变更后检查有效管理员，Redis 撤销会话失败时回滚数据库事务。
 */
@Service
@RequiredArgsConstructor
public class RoleServiceImpl implements IRoleService {

    private final RoleMapper roleMapper;
    private final UserMapper userMapper;
    private final AdminGuard adminGuard;
    private final AuthorizationService authorizationService;
    private final SessionUtils sessionUtils;

    /**
     * 分页查询角色，在同一个只读事务中先检查后台入口和查询权限，确保总数、全部关联和返回资料一致。
     *
     * @param query 已校验的页码、页大小、字面关键词和状态
     * @return 按角色 ID 升序的分页
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PageResult<RoleVO> listRoles(KeywordStatusQueryDTO query) {
        adminGuard.requireScope("sys:role:query");
        Page<SysRole> page = new Page<>(query.getPage(), query.getPageSize());
        IPage<SysRole> result = roleMapper.rolePage(page, query);
        IPage<RoleVO> views = result.convert(this::view);
        return PageResult.from(views);
    }

    /**
     * 根据 ID 查询角色详情，在同一个只读事务中读取全部权限和菜单。
     *
     * @param roleId 全局目标角色 ID
     * @return 角色详情，不存在时在权限检查后返回 404
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public RoleVO detail(long roleId) {
        adminGuard.requireScope("sys:role:query");
        SysRole role = roleMapper.selectById(roleId);
        return view(requireRole(role));
    }

    /**
     * 创建角色，初始权限和菜单均为空。
     *
     * @param request 已校验的创建字段，默认值由入口模型确定
     * @return 回查数据库审计时间后的角色；编码冲突回滚，不分配任何权限和菜单
     */
    @Override
    @Transactional
    @OperationLog(type = OperationLogType.CREATE, target = "sys:role", permission = "sys:role:create")
    public RoleVO create(RoleCreateDTO request) {
        adminGuard.requireScope("sys:role:create");

        // 只填写允许创建的角色字段。
        SysRole role = SysRole.builder()
                .roleCode(request.getRoleCode())
                .roleName(request.getRoleName())
                .description(request.getDescription())
                .dataScope(request.getDataScope())
                .status(request.getStatus())
                .build();

        // 保存角色并回查数据库生成的时间，授权由单独的操作完成。
        roleMapper.insert(role);
        SysRole created = roleMapper.selectById(role.getRoleId());
        return view(created);
    }

    /**
     * 更新角色资料，数据范围改变时撤销关联用户的全部会话。
     *
     * @param roleId 目标角色
     * @param request 完整资料，编码不可修改
     * @return 更新资料；最后管理员保护或 Redis 失败时整笔回滚
     */
    @Override
    @Transactional
    @OperationLog(type = OperationLogType.UPDATE, target = "sys:role", permission = "sys:role:update", targetIdArgument = 0)
    public RoleVO update(long roleId, RoleUpdateDTO request) {
        List<Long> affected = requireRoleAccess(roleId, "sys:role:update");
        SysRole role = requireRole(roleMapper.selectById(roleId));
        boolean changed = !role.getDataScope().equals(request.getDataScope());

        // 完整替换允许修改的字段，角色码和全部授权关联保留。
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
        return view(updated);
    }

    /**
     * 在同一事务内替换角色权限和菜单，自动补齐上级菜单。
     *
     * @param roleId 目标角色
     * @param request 不重复的明确权限及菜单集合，空数组清空
     * @return 含最终祖先集合的新资料；任一校验、保护或撤销失败整笔回滚
     */
    @Override
    @Transactional
    @OperationLog(type = OperationLogType.GRANT, target = "sys:role", permission = "sys:role:grant", targetIdArgument = 0)
    public RoleVO grants(long roleId, RoleGrantDTO request) {
        List<Long> affected = requireRoleAccess(roleId, "sys:role:grant");
        SysRole role = requireRole(roleMapper.selectById(roleId));

        List<Long> permissions = request.getPermissionIds().stream().sorted().toList();
        if (CollUtil.isNotEmpty(permissions)) {
            List<Long> enabledIds = roleMapper.loadEnabledPermissions(permissions);
            if (enabledIds.size() != permissions.size()) {
                throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCodeConstant.VALIDATION_ERROR, MessageConstant.INVALID_PERMISSION_IDS);
            }
        }

        // 补齐上级菜单，检查页面和按钮所需的权限是否都在本次授权中。
        List<Long> menus = completeMenus(request.getMenuIds(), new HashSet<>(permissions));

        // 只有最终授权集合发生变化时才替换两张关联表。
        if (permissions.equals(roleMapper.permissionIds(roleId)) && menus.equals(roleMapper.menuIds(roleId))) {
            return view(role);
        }
        roleMapper.deletePermissions(roleId);
        roleMapper.deleteMenus(roleId);
        if (!permissions.isEmpty()) {
            roleMapper.insertPermissions(roleId, permissions);
        }
        if (!menus.isEmpty()) {
            roleMapper.insertMenus(roleId, menus);
        }

        // 确认仍有有效管理员，再撤销关联用户的会话，撤销失败则回滚授权。
        protectAdmin(roleId);
        revoke(affected);
        return view(roleMapper.selectById(roleId));
    }

    /**
     * 批量删除角色，先检查整批目标，删除后撤销所有受影响用户的会话。
     *
     * @param items 选中的记录 ID
     */
    @Override
    @Transactional
    @OperationLog(type = OperationLogType.BATCH_DELETE, target = "sys:role", permission = "sys:role:delete")
    public void deleteBatch(List<String> items) {
        lockAdminGuard();
        adminGuard.requireScope("sys:role:delete");
        List<Long> sorted = BatchUtils.ids(items);
        Set<Long> affected = new TreeSet<>();
        for (long roleId : sorted) {
            affected.addAll(roleMapper.userIds(roleId));
        }

        for (long roleId : sorted) {
            SysRole role = requireRole(roleMapper.selectById(roleId));
            if (Set.of(AuthConstant.ROLE_ADMIN, AuthConstant.ROLE_AUTHOR, AuthConstant.ROLE_MEMBER).contains(role.getRoleCode())) {
                throw new BusinessException(HttpStatus.CONFLICT.value(), ErrorCodeConstant.STATE_CONFLICT, MessageConstant.BUILT_IN_ROLE_CANNOT_DELETE);
            }
        }

        // 先清理用户角色、角色权限和角色菜单关联，再删角色。
        for (long roleId : sorted) {
            roleMapper.deleteUserRoles(roleId);
            roleMapper.deletePermissions(roleId);
            roleMapper.deleteMenus(roleId);
            roleMapper.deleteById(roleId);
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
    @CacheEvict(cacheNames = {CacheConstant.COMMENTS, CacheConstant.MESSAGES}, allEntries = true)
    @OperationLog(type = OperationLogType.BATCH_STATUS, target = "sys:role", permission = "sys:role:update")
    public void changeStatusBatch(List<String> items, int status) {
        lockAdminGuard();
        adminGuard.requireScope("sys:role:update");
        List<Long> sorted = BatchUtils.ids(items);
        List<SysRole> rows = roleMapper.selectByIds(sorted);
        BatchUtils.requireCount(sorted, rows.size(), MessageConstant.ROLE_NOT_FOUND);

        // 只更新状态变化的角色，汇总需要撤销会话的用户。
        boolean adminChanged = false;
        Set<Long> revoked = new TreeSet<>();
        for (SysRole row : rows) {
            long id = row.getRoleId();
            if (row.getStatus() != status) {
                roleMapper.updateStatus(id, status);
                row.setStatus(status);
                adminChanged |= id == AuthConstant.ROLE_ADMIN_ID;
                revoked.addAll(roleMapper.userIds(id));
            }
        }

        // 管理员角色状态改变时，按整批修改后的结果检查有效管理员。
        if (adminChanged) {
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

    /** 先锁固定管理员角色行，防止并发写入同时通过最后有效管理员检查。 */
    private void lockAdminGuard() {
        if (userMapper.lockAdminGuard() == null) {
            throw new BusinessException(HttpStatus.SERVICE_UNAVAILABLE.value(),
                    ErrorCodeConstant.SERVICE_UNAVAILABLE, MessageConstant.ADMIN_ROLE_NOT_INITIALIZED);
        }
    }

    /**
     * 先取得管理员保护锁，再检查权限和关联用户。
     *
     * @param roleId 目标角色
     * @param permission 当前操作权限
     * @return 全部关联用户 ID，包含禁用用户，供提交前撤销所有会话
     */
    private List<Long> requireRoleAccess(long roleId, String permission) {
        lockAdminGuard();
        adminGuard.requireScope(permission);
        return roleMapper.userIds(roleId);
    }

    /**
     * 补齐上级菜单，逐个检查启用状态、循环、父类型和实际授予的权限。
     *
     * @param selected 已校验的格式的菜单 ID 集合
     * @param permissions 本次明确选择且已确认启用的权限，不隐式增加
     * @return 去重并升序的最终菜单集合；任一节点或祖先无效则拒绝全部保存
     */
    private List<Long> completeMenus(List<Long> selected, Set<Long> permissions) {
        if (CollUtil.isEmpty(selected)) {
            return List.of();
        }
        // 1. 建立完整菜单索引
        Map<Long, SysMenu> nodes = new HashMap<>();
        roleMapper.allMenus().forEach(node -> nodes.put(node.getMenuId(), node));
        Set<Long> result = new TreeSet<>();
        // 2. 为每个选中项补齐祖先节点
        for (long id : selected) {
            addMenuChain(id, nodes, permissions, result);
        }
        return List.copyOf(result);
    }

    /**
     * 从选中节点向上逐级校验，当前路径单独判环，允许不同菜单共用祖先。
     *
     * @param menuId 选中的菜单 ID
     * @param nodes 全量菜单
     * @param permissions 本次明确授予的权限 ID
     * @param result 汇总选中菜单及其祖先的集合
     */
    private void addMenuChain(long menuId, Map<Long, SysMenu> nodes, Set<Long> permissions, Set<Long> result) {
        Set<Long> chain = new HashSet<>();
        SysMenu node = nodes.get(menuId);
        while (true) {
            // 1. 检查菜单状态、类型和循环引用
            if (node == null || node.getStatus() != StatusConstant.ENABLED || !chain.add(node.getMenuId())
                    || (!AuthConstant.MENU_DIRECTORY.equals(node.getMenuType()) && !permissions.contains(node.getPermissionId()))) {
                throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCodeConstant.VALIDATION_ERROR, MessageConstant.INVALID_MENU_PERMISSIONS);
            }
            // 2. 收集当前菜单，按钮不能作为根节点
            result.add(node.getMenuId());
            if (node.getParentId() == null) {
                if (AuthConstant.MENU_BUTTON.equals(node.getMenuType())) {
                    throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCodeConstant.VALIDATION_ERROR, MessageConstant.BUTTON_REQUIRES_PAGE);
                }
                return;
            }
            // 3. 核对父菜单类型后继续向上追溯
            SysMenu parent = nodes.get(node.getParentId());
            String parentType = AuthConstant.MENU_BUTTON.equals(node.getMenuType()) ? AuthConstant.MENU_PAGE : AuthConstant.MENU_DIRECTORY;
            if (parent == null || !parentType.equals(parent.getMenuType())) {
                throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCodeConstant.VALIDATION_ERROR, MessageConstant.INVALID_MENU_ANCESTOR);
            }
            node = parent;
        }
    }

    /**
     * 固定保护锁内检查修改后的 admin 角色和系统管理权限，确保仍有有效管理员。
     *
     * @param roleId 已修改角色；其他角色不影响固定 admin 条件
     * @throws BusinessException 最后管理员将失效，数据库写入必须回滚
     */
    private void protectAdmin(long roleId) {
        if (roleId == AuthConstant.ROLE_ADMIN_ID) {
            requireRemainingAdmin();
        }
    }

    /**
     * 逐个撤销所有会话，并在事务提交后失效这些用户的授权缓存。
     *
     * @param affected 关联用户；Redis 任一失败直接抛出以回滚数据库
     */
    private void revoke(Collection<Long> affected) {
        for (long userId : affected) {
            sessionUtils.revokeAll(userId);
        }
        authorizationService.evictAfterCommit(affected);
    }

    /**
     * 检查角色是否存在，禁用角色也允许查询。
     *
     * @param role 当前查询结果
     * @return 存在的角色实体
     */
    private SysRole requireRole(SysRole role) {
        if (role == null) {
            throw new BusinessException(HttpStatus.NOT_FOUND.value(), ErrorCodeConstant.NOT_FOUND, MessageConstant.ROLE_NOT_FOUND);
        }
        return role;
    }

    /**
     * 返回角色资料和排序后的完整关联，禁用项也保留；调用方要在同一个只读事务内读取。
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
