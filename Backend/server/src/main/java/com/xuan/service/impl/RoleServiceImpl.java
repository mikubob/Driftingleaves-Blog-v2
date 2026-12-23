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
 * 角色服务实现类
 * 分配角色权限和菜单，授权变更涉及管理员资格时加锁检查最后一名有效管理员。
 */
@Service
@RequiredArgsConstructor
public class RoleServiceImpl implements IRoleService {

    /**
     * 角色数据访问层
     */
    private final RoleMapper roleMapper;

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
     * 分页查询角色列表
     * 在同一只读事务中先检查后台入口与查询权限，确保总数、角色资料和关联授权处于一致快照。
     *
     * @param query 已校验的页码、页大小、字面关键词与状态筛选条件
     * @return 按角色 ID 升序排列的分页结果
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PageResult<RoleVO> listRoles(KeywordStatusQueryDTO query) {
        // 1. 校验后台角色查询权限
        adminGuard.requireScope("sys:role:query");

        // 2. 分页查询角色并组装包含关联权限与菜单的视图
        Page<SysRole> page = new Page<>(query.getPage(), query.getPageSize());
        IPage<SysRole> result = roleMapper.rolePage(page, query);
        IPage<RoleVO> views = result.convert(this::view);
        return PageResult.from(views);
    }

    /**
     * 根据 ID 查询角色详情
     * 在同一只读事务中读取角色资料及其全部权限和菜单关联，禁用角色同样可查。
     *
     * @param roleId 全局目标角色 ID
     * @return 角色详情视图，不存在时在权限校验通过后返回 404
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public RoleVO detail(long roleId) {
        // 1. 校验后台角色查询权限
        adminGuard.requireScope("sys:role:query");

        // 2. 查询角色记录并校验存在性
        SysRole role = roleMapper.selectById(roleId);
        return view(requireRole(role));
    }

    /**
     * 创建角色
     * 仅保存基础角色资料，初始权限和菜单集合均为空，编码冲突时事务自动回滚。
     *
     * @param request 已校验的角色创建参数及默认值
     * @return 回查数据库审计时间后的角色详情视图
     */
    @Override
    @Transactional
    @OperationLog(type = OperationLogType.CREATE, target = "sys:role", permission = "sys:role:create")
    public RoleVO create(RoleCreateDTO request) {
        // 1. 校验后台角色创建权限
        adminGuard.requireScope("sys:role:create");

        // 2. 组装允许创建的角色基础字段
        SysRole role = SysRole.builder()
                .roleCode(request.getRoleCode())
                .roleName(request.getRoleName())
                .description(request.getDescription())
                .dataScope(request.getDataScope())
                .status(request.getStatus())
                .build();

        // 3. 写入数据库并回查审计时间，权限与菜单通过独立授权接口分配
        roleMapper.insert(role);
        SysRole created = roleMapper.selectById(role.getRoleId());
        return view(created);
    }

    /**
     * 更新角色基础资料
     * 保留角色编码与既有授权；当数据范围发生变化时，检查最后有效管理员并撤销全部关联用户会话。
     *
     * @param roleId 目标角色 ID
     * @param request 允许更新的完整资料（不包含角色码）
     * @return 更新并回查后的角色详情视图；管理员保护或 Redis 撤销失败时整笔回滚
     */
    @Override
    @Transactional
    @OperationLog(type = OperationLogType.UPDATE, target = "sys:role", permission = "sys:role:update", targetIdArgument = 0)
    public RoleVO update(long roleId, RoleUpdateDTO request) {
        // 1. 获取管理员保护锁、校验更新权限并收集关联用户
        List<Long> affected = requireRoleAccess(roleId, "sys:role:update");

        // 2. 查询目标角色并记录数据范围是否发生变化
        SysRole role = requireRole(roleMapper.selectById(roleId));
        boolean changed = !role.getDataScope().equals(request.getDataScope());

        // 3. 完整替换允许修改的字段，保留角色码与全部授权关联
        role.setRoleName(request.getRoleName());
        role.setDescription(request.getDescription());
        role.setDataScope(request.getDataScope());
        roleMapper.updateRole(role);

        // 4. 若数据范围发生变化，先确认仍有有效管理员，再撤销关联用户会话
        if (changed) {
            protectAdmin(roleId);
            revoke(affected);
        }

        // 5. 回查最新角色记录并返回视图
        SysRole updated = roleMapper.selectById(roleId);
        return view(updated);
    }

    /**
     * 替换角色权限和菜单授权
     * 在同一事务内校验启用权限、自动补齐上级菜单并替换关联表，任一校验、保护或会话撤销失败整笔回滚。
     *
     * @param roleId 目标角色 ID
     * @param request 去重后的明确权限 ID 与菜单 ID 集合，空数组表示清空对应授权
     * @return 含最终祖先菜单集合的角色详情视图
     */
    @Override
    @Transactional
    @OperationLog(type = OperationLogType.GRANT, target = "sys:role", permission = "sys:role:grant", targetIdArgument = 0)
    public RoleVO grants(long roleId, RoleGrantDTO request) {
        // 1. 获取管理员保护锁、校验授权权限并确认角色存在
        List<Long> affected = requireRoleAccess(roleId, "sys:role:grant");
        SysRole role = requireRole(roleMapper.selectById(roleId));

        // 2. 排序并校验本次授予的权限 ID 是否全部存在且处于启用状态
        List<Long> permissions = request.getPermissionIds().stream().sorted().toList();
        if (CollUtil.isNotEmpty(permissions)) {
            List<Long> enabledIds = roleMapper.loadEnabledPermissions(permissions);
            if (enabledIds.size() != permissions.size()) {
                throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCodeConstant.VALIDATION_ERROR, MessageConstant.INVALID_PERMISSION_IDS);
            }
        }

        // 3. 自动补齐上级菜单，并校验页面和按钮所需权限是否都在本次授权集合中
        List<Long> menus = completeMenus(request.getMenuIds(), new HashSet<>(permissions));

        // 4. 最终权限和菜单集合均无变化时跳过写入，直接返回当前视图
        if (permissions.equals(roleMapper.permissionIds(roleId)) && menus.equals(roleMapper.menuIds(roleId))) {
            return view(role);
        }

        // 5. 先清空原授权，再写入最新的角色权限和角色菜单关联
        roleMapper.deletePermissions(roleId);
        roleMapper.deleteMenus(roleId);
        if (!permissions.isEmpty()) {
            roleMapper.insertPermissions(roleId, permissions);
        }
        if (!menus.isEmpty()) {
            roleMapper.insertMenus(roleId, menus);
        }

        // 6. 确认仍有有效管理员并撤销关联用户会话，最后回查最新角色视图
        protectAdmin(roleId);
        revoke(affected);
        return view(roleMapper.selectById(roleId));
    }

    /**
     * 批量删除角色
     * 先加锁并逐一检查整批目标（禁止删除内置角色），清理全部关联后再删除角色，并撤销受影响用户会话。
     *
     * @param items 选中的角色 ID 字符串列表
     */
    @Override
    @Transactional
    @OperationLog(type = OperationLogType.BATCH_DELETE, target = "sys:role", permission = "sys:role:delete")
    public void deleteBatch(List<String> items) {
        // 1. 获取管理员保护锁并校验删除权限
        lockAdminGuard();
        adminGuard.requireScope("sys:role:delete");

        // 2. 解析目标 ID 并汇总所有关联的受影响用户
        List<Long> sorted = BatchUtils.ids(items);
        Set<Long> affected = new TreeSet<>();
        for (long roleId : sorted) {
            affected.addAll(roleMapper.userIds(roleId));
        }

        // 3. 逐一检查角色是否存在，内置基础角色不允许删除
        for (long roleId : sorted) {
            SysRole role = requireRole(roleMapper.selectById(roleId));
            if (Set.of(AuthConstant.ROLE_ADMIN, AuthConstant.ROLE_AUTHOR, AuthConstant.ROLE_MEMBER).contains(role.getRoleCode())) {
                throw new BusinessException(HttpStatus.CONFLICT.value(), ErrorCodeConstant.STATE_CONFLICT, MessageConstant.BUILT_IN_ROLE_CANNOT_DELETE);
            }
        }

        // 4. 先清理用户角色、角色权限和角色菜单关联，再删除角色本身
        for (long roleId : sorted) {
            roleMapper.deleteUserRoles(roleId);
            roleMapper.deletePermissions(roleId);
            roleMapper.deleteMenus(roleId);
            roleMapper.deleteById(roleId);
        }

        // 5. 确认变更后仍有有效管理员，再撤销受影响用户的全部会话
        requireRemainingAdmin();
        revoke(affected);
    }

    /**
     * 批量切换角色启停状态
     * 先检查整批目标存在性，仅更新状态变化项；涉及管理员角色时按最终状态校验有效管理员，最后撤销受影响用户会话。
     *
     * @param items 选中的角色 ID 字符串列表
     * @param status 目标启用状态
     */
    @Override
    @Transactional
    @CacheEvict(cacheNames = {CacheConstant.COMMENTS, CacheConstant.MESSAGES}, allEntries = true)
    @OperationLog(type = OperationLogType.BATCH_STATUS, target = "sys:role", permission = "sys:role:update")
    public void changeStatusBatch(List<String> items, int status) {
        // 1. 获取管理员保护锁并校验更新权限
        lockAdminGuard();
        adminGuard.requireScope("sys:role:update");

        // 2. 解析目标 ID 并批量读取，确认全部角色记录均存在
        List<Long> sorted = BatchUtils.ids(items);
        List<SysRole> rows = roleMapper.selectByIds(sorted);
        BatchUtils.requireCount(sorted, rows.size(), MessageConstant.ROLE_NOT_FOUND);

        // 3. 只更新状态发生变化的角色，汇总需要撤销会话的用户及是否涉及管理员角色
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

        // 4. 管理员角色状态变化时，按整批修改后的最终结果检查有效管理员人数
        if (adminChanged) {
            requireRemainingAdmin();
        }

        // 5. 撤销受影响用户的会话并安排提交后清理授权缓存
        revoke(revoked);
    }

    /**
     * 检查变更后的有效管理员人数
     * 必须在管理员保护锁内调用，若系统失去最后一名有效管理员则抛出冲突异常并回滚事务。
     */
    private void requireRemainingAdmin() {
        if (userMapper.effectiveAdminCount(AuthorizationProvider.ADMIN_PERMISSIONS) == 0) {
            throw new BusinessException(HttpStatus.CONFLICT.value(), ErrorCodeConstant.LAST_ADMIN, MessageConstant.LAST_ADMIN_REQUIRED);
        }
    }

    /**
     * 获取固定管理员角色的行级保护锁
     * 用于串行化可能影响管理员资格的并发写入，防止并发请求同时通过最后有效管理员校验。
     */
    private void lockAdminGuard() {
        if (userMapper.lockAdminGuard() == null) {
            throw new BusinessException(HttpStatus.SERVICE_UNAVAILABLE.value(),
                    ErrorCodeConstant.SERVICE_UNAVAILABLE, MessageConstant.ADMIN_ROLE_NOT_INITIALIZED);
        }
    }

    /**
     * 校验角色操作前置条件并读取关联用户
     * 先获取管理员保护锁，再校验后台操作权限并查询目标角色的全部关联用户。
     *
     * @param roleId 目标角色 ID
     * @param permission 当前操作所需权限编码
     * @return 全部关联用户 ID 列表（包含禁用用户），供提交前撤销会话
     */
    private List<Long> requireRoleAccess(long roleId, String permission) {
        lockAdminGuard();
        adminGuard.requireScope(permission);
        return roleMapper.userIds(roleId);
    }

    /**
     * 补齐选中菜单的全部上级祖先节点
     * 逐级校验菜单启用状态、循环引用、父节点类型与实际授予的权限，任一节点无效则拒绝整次授权。
     *
     * @param selected 已校验格式的选中菜单 ID 列表
     * @param permissions 本次明确选择且已确认启用的权限 ID 集合，不隐式补权
     * @return 去重并升序排列的最终菜单 ID 列表
     */
    private List<Long> completeMenus(List<Long> selected, Set<Long> permissions) {
        if (CollUtil.isEmpty(selected)) {
            return List.of();
        }

        // 1. 建立全量菜单映射索引，避免循环查库
        Map<Long, SysMenu> nodes = new HashMap<>();
        roleMapper.allMenus().forEach(node -> nodes.put(node.getMenuId(), node));
        Set<Long> result = new TreeSet<>();

        // 2. 为每个选中菜单向上追溯并补齐所有祖先节点
        for (long id : selected) {
            addMenuChain(id, nodes, permissions, result);
        }
        return List.copyOf(result);
    }

    /**
     * 从选中菜单节点向上逐级校验并收集祖先链路
     * 仅在当前追溯路径内检测循环引用，允许不同菜单共用同一上级祖先。
     *
     * @param menuId 选中的起始菜单 ID
     * @param nodes 全量菜单索引表
     * @param permissions 本次明确授予的权限 ID 集合
     * @param result 汇总选中菜单及其祖先节点的结果集合
     */
    private void addMenuChain(long menuId, Map<Long, SysMenu> nodes, Set<Long> permissions, Set<Long> result) {
        Set<Long> chain = new HashSet<>();
        SysMenu node = nodes.get(menuId);
        while (true) {
            // 1. 校验节点存在性、启用状态、是否成环，以及非目录节点所需权限是否已授予
            if (node == null || node.getStatus() != StatusConstant.ENABLED || !chain.add(node.getMenuId())
                    || (!AuthConstant.MENU_DIRECTORY.equals(node.getMenuType()) && !permissions.contains(node.getPermissionId()))) {
                throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCodeConstant.VALIDATION_ERROR, MessageConstant.INVALID_MENU_PERMISSIONS);
            }

            // 2. 收集当前菜单；若已到达根节点，校验按钮类型不能独立作为根节点
            result.add(node.getMenuId());
            if (node.getParentId() == null) {
                if (AuthConstant.MENU_BUTTON.equals(node.getMenuType())) {
                    throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCodeConstant.VALIDATION_ERROR, MessageConstant.BUTTON_REQUIRES_PAGE);
                }
                return;
            }

            // 3. 核对父菜单类型（按钮父级须为页面，其余父级须为目录）后继续向上追溯
            SysMenu parent = nodes.get(node.getParentId());
            String parentType = AuthConstant.MENU_BUTTON.equals(node.getMenuType()) ? AuthConstant.MENU_PAGE : AuthConstant.MENU_DIRECTORY;
            if (parent == null || !parentType.equals(parent.getMenuType())) {
                throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCodeConstant.VALIDATION_ERROR, MessageConstant.INVALID_MENU_ANCESTOR);
            }
            node = parent;
        }
    }

    /**
     * 检查管理员角色变更后的有效管理员留存情况
     * 仅在修改固定 admin 角色时触发校验；若将导致最后有效管理员失效，则抛出异常回滚写入。
     *
     * @param roleId 本次修改的角色 ID
     */
    private void protectAdmin(long roleId) {
        if (roleId == AuthConstant.ROLE_ADMIN_ID) {
            requireRemainingAdmin();
        }
    }

    /**
     * 撤销受影响用户的全部登录会话，并安排事务提交后清理授权缓存
     * Redis 任一撤销失败直接抛出异常以回滚数据库变更。
     *
     * @param affected 已去重的关联用户 ID 集合
     */
    private void revoke(Collection<Long> affected) {
        for (long userId : affected) {
            sessionUtils.revokeAll(userId);
        }
        authorizationService.evictAfterCommit(affected);
    }

    /**
     * 校验角色记录是否存在
     * 禁用状态的角色同样视为有效记录并允许查询。
     *
     * @param role 数据库查询得到的角色实体
     * @return 确认存在的角色实体，不存在时抛出 404 业务异常
     */
    private SysRole requireRole(SysRole role) {
        if (role == null) {
            throw new BusinessException(HttpStatus.NOT_FOUND.value(), ErrorCodeConstant.NOT_FOUND, MessageConstant.ROLE_NOT_FOUND);
        }
        return role;
    }

    /**
     * 将角色实体转换为对外展示视图
     * 同时加载排序后的完整权限与菜单关联（包含禁用项），调用方须在同一只读事务内执行。
     *
     * @param role 已确认存在的角色实体
     * @return 角色详情视图对象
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
