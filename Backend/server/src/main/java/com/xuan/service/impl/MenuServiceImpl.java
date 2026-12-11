package com.xuan.service.impl;

import cn.hutool.core.collection.CollUtil;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.xuan.annotation.OperationLog;
import com.xuan.constant.AccessManagementMessages;
import com.xuan.constant.ErrorCode;
import com.xuan.constant.MenuType;
import com.xuan.constant.PermissionCodes;
import com.xuan.dto.BatchItemDTO;
import com.xuan.dto.MenuCreateDTO;
import com.xuan.dto.MenuUpdateDTO;
import com.xuan.entity.SysMenu;
import com.xuan.enumeration.OperationLogType;
import com.xuan.exception.BusinessException;
import com.xuan.mapper.AuthorizationMapper.MenuGrant;
import com.xuan.mapper.ManualOrderScope;
import com.xuan.mapper.MenuMapper;
import com.xuan.mapper.PermissionMapper;
import com.xuan.mapper.UserMapper;
import com.xuan.model.ManualOrderRow;
import com.xuan.model.ResourceVersion;
import com.xuan.security.AuthorizationProvider;
import com.xuan.service.IMenuService;
import com.xuan.service.IUserService;
import com.xuan.service.ManualOrderService;
import com.xuan.session.SessionManager;
import com.xuan.utils.BatchUtils;
import com.xuan.utils.IdUtils;
import com.xuan.utils.RevisionUtils;
import com.xuan.utils.TokenUtils;
import com.xuan.vo.BatchVersionsVO;
import com.xuan.vo.MenuNodeVO;
import com.xuan.vo.MenuProfileVO;
import com.xuan.vo.MenuVO;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * 菜单结构和授权写入共用固定检查点，实时读库；改菜单不撤销独立接口权限或会话。
 */
@Service
@RequiredArgsConstructor
public class MenuServiceImpl extends ServiceImpl<MenuMapper, SysMenu> implements IMenuService {
    private final ManualOrderService manualOrderService;

    /**
     * 这些键与 SQL 种子的前端注册约定一致，键存在不代表对应页面或业务已经实现。
     */
    private static final Set<String> COMPONENTS = Set.of("Layout", "content/article/index", "content/category/index",
            "content/tag/index", "content/comment/index", "content/link/index", "content/file/index",
            "content/message/index", "content/music/index", "content/rss/index", "system/user/index",
            "system/role/index", "system/menu/index", "system/permission/index", "system/config/index",
            "system/log/index", "home/profile/index", "home/social/index", "cv/experience/index", "cv/skill/index",
            "statistics/overview/index", "statistics/visitor/index", "statistics/view/index");
    private static final Set<String> ICONS = Set.of("document", "setting", "home", "chart", "folder", "tag", "chat",
            "link", "picture", "music", "mail", "user", "lock", "menu", "key");
    private final MenuMapper menuMapper;
    private final PermissionMapper permissionMapper;
    private final UserMapper userMapper;
    private final IUserService userService;
    private final AuthorizationProvider authorizationProvider;
    private final SessionManager sessionManager;
    private final JsonMapper jsonMapper;

    /**
     * 查询完整后台菜单树，在同一个只读事务中先检查后台入口和查询权限，不按本人菜单范围筛选。
     *
     * @return 全状态菜单，保留空目录、隐藏及按钮，逐层按排序值和 ID 升序
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public List<MenuNodeVO> tree() {
        requireAdmin("sys:menu:query");
        Map<Long, List<MenuGrant>> children = new HashMap<>();
        for (MenuGrant node : menuMapper.allMenus()) {
            children.computeIfAbsent(node.getParentId(), key -> new ArrayList<>()).add(node);
        }
        return build(null, children);
    }

    /**
     * 根据id查询菜单详情及版本，在同一个只读事务中先检查权限，禁用菜单也能管理。
     *
     * @param menuId 目标菜单
     * @return 详情与带引号版本；不存在返回 404
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public MenuProfileVO detail(long menuId) {
        requireAdmin("sys:menu:query");
        return profile(requireMenu(menuMapper.selectById(menuId)));
    }

    /**
     * 先拿保护锁和操作者锁，再查身份、字段、祖先和访问权限，创建后不自动关联角色。
     *
     * @param request 已经格式校验和默认值处理的创建字段
     * @return 回查数据库审计时间的菜单；校验或唯一冲突整笔回滚
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @OperationLog(type = OperationLogType.CREATE, target = "sys:menu", permission = "sys:menu:create")
    public MenuVO create(MenuCreateDTO request) {
        Map<Long, SysMenu> nodes = lockStructure(null);
        requireAdmin("sys:menu:create");
        SysMenu menu = SysMenu.builder()
                .parentId(request.getParentId())
                .menuCode(request.getMenuCode())
                .menuName(request.getMenuName())
                .menuType(request.getMenuType())
                .routeName(request.getRouteName())
                .path(request.getPath())
                .component(request.getComponent())
                .icon(request.getIcon())
                .permissionId(request.getPermissionId())
                .sortOrder(request.getSortOrder())
                .isVisible(request.getIsVisible())
                .keepAlive(request.getKeepAlive())
                .status(request.getStatus())
                .build();
        validateFields(menu);
        validateChain(menu, nodes);
        menuMapper.insert(menu);
        return view(menuMapper.selectById(menu.getMenuId()));
    }

    /**
     * 同一个结构锁事务里重查原 Token、后台和业务权限、版本，再完整替换并检查所有受影响后代。
     *
     * @param menuId 目标菜单
     * @param request 全部允许修改的字段，编码和审计字段不可输入
     * @param revision 单个带引号版本；缺失 428、格式错误 400、过期 412
     * @return 新详情及版本；不补角色祖先或新门禁权限，不撤销会话，失败整笔回滚
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @OperationLog(type = OperationLogType.UPDATE, target = "sys:menu", permission = "sys:menu:update", targetIdArgument = 0)
    public MenuProfileVO update(long menuId, MenuUpdateDTO request, String revision) {
        // 1. 依次锁结构检查点、升序用户、目标菜单，按最新提交的树查版本和结构。
        Map<Long, SysMenu> nodes = lockStructure(menuId);
        SysMenu menu = menuMapper.lockById(menuId);
        requireAdmin("sys:menu:update");
        menu = requireMenu(menu);
        checkRevision(menu, revision);
        menu.setParentId(request.getParentId());
        menu.setMenuName(request.getMenuName());
        menu.setMenuType(request.getMenuType());
        menu.setRouteName(request.getRouteName());
        menu.setPath(request.getPath());
        menu.setComponent(request.getComponent());
        menu.setIcon(request.getIcon());
        menu.setPermissionId(request.getPermissionId());
        menu.setSortOrder(request.getSortOrder());
        menu.setIsVisible(request.getIsVisible());
        menu.setKeepAlive(request.getKeepAlive());

        // 2. 把候选菜单放回整棵树里检查，不能引用自己、移到后代或因改类型破坏整个分支。
        validateFields(menu);
        nodes.put(menuId, menu);
        for (long id : descendants(menuId, nodes)) {
            validateChain(nodes.get(id), nodes);
        }

        // 3. 角色关联都保留，下次查询本人菜单时按新结构和访问权限实时计算。
        menuMapper.updateMenu(menu);
        return profile(menuMapper.selectById(menuId));
    }

    /**
     * 实时查启用账号、原 Token、后台入口和菜单业务权限，SELF 不缩小整棵菜单树。
     *
     * @param permission 当前 sys:menu 操作权限
     */
    private void requireAdmin(String permission) {
        long actor = userService.requireCurrent();
        sessionManager.requireActive(sessionManager.currentToken(), actor);
        authorizationProvider.requireScope(actor, PermissionCodes.ADMIN_ACCESS);
        authorizationProvider.requireScope(actor, permission);
    }

    /**
     * 写事务先锁固定检查点，再升序锁操作者和受影响用户；目标节点锁到后，入口还要重查身份和权限。
     *
     * @param menuId 目标菜单；创建为 null，仅锁操作者
     * @return 结构锁保护下最新提交的整树，不持有授权缓存；Redis 身份定位失败阻止写入
     */
    private Map<Long, SysMenu> lockStructure(Long menuId) {
        if (userMapper.lockAdminGuard() == null) {
            throw new BusinessException(HttpStatus.SERVICE_UNAVAILABLE.value(), ErrorCode.SERVICE_UNAVAILABLE, AccessManagementMessages.MENU_CHECKPOINT_MISSING);
        }
        Map<Long, SysMenu> nodes = new LinkedHashMap<>();
        menuMapper.allMenus().forEach(node -> nodes.put(node.getMenuId(), node));
        Set<Long> ids = new TreeSet<>();
        if (menuId != null) {
            ids.addAll(menuMapper.userIds(descendants(menuId, nodes)));
        }
        ids.add(sessionManager.currentUserId());
        for (long id : ids) {
            userMapper.lockById(id);
        }
        return nodes;
    }

    /**
     * 查询目标菜单及全部下级菜单，持有结构锁后使用，供关联用户加锁和类型变更检查，记录已访问节点防止循环。
     *
     * @param menuId 分支根 ID
     * @param nodes 已读取的整树
     * @return 包含根的去重 ID 集合，即使目标不存在也保留根以继续标准 404 流程
     */
    private List<Long> descendants(long menuId, Map<Long, SysMenu> nodes) {
        Map<Long, List<Long>> children = new HashMap<>();
        for (SysMenu node : nodes.values()) {
            children.computeIfAbsent(node.getParentId(), key -> new ArrayList<>()).add(node.getMenuId());
        }
        Set<Long> found = new TreeSet<>();
        ArrayDeque<Long> pending = new ArrayDeque<>();
        pending.add(menuId);
        while (CollUtil.isNotEmpty(pending)) {
            long id = pending.remove();
            if (found.add(id)) {
                pending.addAll(children.getOrDefault(id, List.of()));
            }
        }
        return List.copyOf(found);
    }

    /**
     * 检查字段组合、前端允许的键和访问权限是否存在；禁用权限也可保留，不能因此自动放行。
     *
     * @param menu 已完成格式校验和默认值处理的候选菜单，调用方持有结构锁
     * @throws BusinessException 类型形状、路径、组件、图标或权限引用无效时返回 400
     */
    private void validateFields(SysMenu menu) {
        boolean button = MenuType.BUTTON.equals(menu.getMenuType());
        boolean directory = MenuType.DIRECTORY.equals(menu.getMenuType());
        if (button && (menu.getRouteName() != null || menu.getPath() != null || menu.getComponent() != null)) {
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCode.VALIDATION_ERROR, AccessManagementMessages.BUTTON_ROUTE_NOT_ALLOWED);
        }
        if (button && menu.getIsVisible() != 0) {
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCode.VALIDATION_ERROR, AccessManagementMessages.BUTTON_NAVIGATION_NOT_ALLOWED);
        }
        if (!button && (menu.getRouteName() == null || menu.getPath() == null)) {
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCode.VALIDATION_ERROR, AccessManagementMessages.MENU_ROUTE_REQUIRED);
        }
        if (!button && !COMPONENTS.contains(menu.getComponent() == null ? "" : menu.getComponent())) {
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCode.VALIDATION_ERROR, AccessManagementMessages.INVALID_PAGE_COMPONENT);
        }
        if (!MenuType.MENU.equals(menu.getMenuType()) && menu.getKeepAlive() != 0) {
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCode.VALIDATION_ERROR, AccessManagementMessages.PAGE_ONLY_CACHING);
        }
        if (menu.getIcon() != null && !ICONS.contains(menu.getIcon())) {
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCode.VALIDATION_ERROR, AccessManagementMessages.INVALID_MENU_ICON);
        }
        if (directory && menu.getPermissionId() != null) {
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCode.VALIDATION_ERROR, AccessManagementMessages.DIRECTORY_PERMISSION_NOT_ALLOWED);
        }
        if (!directory && (menu.getPermissionId() == null || permissionMapper.selectById(menu.getPermissionId()) == null)) {
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCode.VALIDATION_ERROR, AccessManagementMessages.MENU_PERMISSION_REQUIRED);
        }
        if (!button) {
            validatePath(menu.getPath());
        }
    }

    /**
     * 内部路由只收 ASCII，解码后也要查，协议、父目录、查询、片段、反斜线和控制字符都拒绝。
     *
     * @param path 已确认非空的 D/M 路径
     * @throws BusinessException 非法 URI 或路径返回 400；不将路由解释为 API 授权规则
     */
    private void validatePath(String path) {
        String decoded;
        try {
            decoded = URI.create(path).getPath();
        } catch (IllegalArgumentException exception) {
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCode.VALIDATION_ERROR, AccessManagementMessages.INVALID_INTERNAL_ROUTE_PATH);
        }
        for (String value : Arrays.asList(path, decoded)) {
            if (value == null || !value.startsWith("/") || value.startsWith("//") || value.contains("..")
                    || value.contains("\\") || value.contains(":") || value.contains("?") || value.contains("#")
                    || value.chars().anyMatch(character -> character < 33 || character > 126)) {
                throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCode.VALIDATION_ERROR, AccessManagementMessages.INVALID_MENU_ROUTE_PATH);
            }
        }
    }

    /**
     * 检查全部上级菜单及父菜单类型，必须持有结构锁；启停不影响结构规则，不要求父菜单启用。
     *
     * @param menu 候选节点或受影响后代
     * @param nodes 包含候选变更的整树
     * @throws BusinessException 自引用、移入后代、无效父节点或 D/M/B 层级错误均返回 400
     */
    private void validateChain(SysMenu menu, Map<Long, SysMenu> nodes) {
        Set<Long> seen = new HashSet<>();
        SysMenu node = menu;
        while (true) {
            if (!seen.add(node.getMenuId())) {
                throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCode.VALIDATION_ERROR, AccessManagementMessages.MENU_CYCLE);
            }
            if (node.getParentId() == null) {
                if (MenuType.BUTTON.equals(node.getMenuType())) {
                    throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCode.VALIDATION_ERROR, AccessManagementMessages.BUTTON_REQUIRES_PAGE);
                }
                return;
            }
            SysMenu parent = nodes.get(node.getParentId());
            if (parent == null || !(MenuType.BUTTON.equals(node.getMenuType())
                    ? MenuType.MENU.equals(parent.getMenuType()) : MenuType.DIRECTORY.equals(parent.getMenuType()))) {
                throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCode.VALIDATION_ERROR, AccessManagementMessages.INVALID_MENU_PARENT);
            }
            node = parent;
        }
    }

    /**
     * 调用方要在同一个只读事务中查询，节点已按排序值和 ID 排好，这里逐层组装完整树。
     *
     * @param parentId 当前父 ID，根为 null
     * @param children 完整节点的父子分组
     * @return 保留全部状态、空目录和按钮的 MenuNode 列表
     */
    private List<MenuNodeVO> build(Long parentId, Map<Long, List<MenuGrant>> children) {
        List<MenuNodeVO> result = new ArrayList<>();
        for (MenuGrant node : children.getOrDefault(parentId, List.of())) {
            result.add(MenuNodeVO.builder()
                    .menuId(node.getMenuId())
                    .parentId(node.getParentId())
                    .menuCode(node.getMenuCode())
                    .menuName(node.getMenuName())
                    .menuType(node.getMenuType())
                    .routeName(node.getRouteName())
                    .path(node.getPath())
                    .component(node.getComponent())
                    .icon(node.getIcon())
                    .permissionId(node.getPermissionId())
                    .sortOrder(node.getSortOrder())
                    .isVisible(node.getIsVisible())
                    .keepAlive(node.getKeepAlive())
                    .status(node.getStatus())
                    .createTime(node.getCreateTime())
                    .updateTime(node.getUpdateTime())
                    .permissionCode(node.getPermissionCode())
                    .children(build(node.getMenuId(), children))
                    .build());
        }
        return result;
    }

    /**
     * 先检查权限，再确认菜单是否存在，禁用项也能查到。
     *
     * @param menu 数据库查询结果
     * @return 存在的菜单，不存在返回 404
     */
    private SysMenu requireMenu(SysMenu menu) {
        if (menu == null) {
            throw new BusinessException(HttpStatus.NOT_FOUND.value(), ErrorCode.NOT_FOUND, AccessManagementMessages.MENU_NOT_FOUND);
        }
        return menu;
    }

    /**
     * 拿到菜单锁后先查单个带引号版本，再查结构、状态和删除引用限制。
     *
     * @param menu 当前锁定节点
     * @param revision 客户端原样传递的详情版本
     */
    private void checkRevision(SysMenu menu, String revision) {
        RevisionUtils.check(profile(menu).getRevision(), revision, AccessManagementMessages.MENU_REVISION_CONFLICT);
    }

    /**
     * 在同一个只读事务或菜单加锁事务中按固定顺序计算业务字段摘要，时间不算版本。
     *
     * @param menu 当前菜单
     * @return 对外详情与带引号 SHA-256 版本；子节点和角色关联不属于菜单可写模型
     */
    private MenuProfileVO profile(SysMenu menu) {
        MenuVO value = view(menu);
        String canonical = jsonMapper.writeValueAsString(Arrays.asList(value.getMenuId(), value.getParentId(), value.getMenuCode(),
                value.getMenuName(), value.getMenuType(), value.getRouteName(), value.getPath(), value.getComponent(), value.getIcon(),
                value.getPermissionId(), value.getSortOrder(), value.getIsVisible(), value.getKeepAlive(), value.getStatus()));
        return MenuProfileVO.builder()
                .menu(value)
                .revision("\"" + TokenUtils.digest(canonical) + "\"")
                .build();
    }

    /**
     * 只把约定字段放进菜单响应，实体以后加字段也不能自动泄露出去。
     *
     * @param menu 同一个只读事务或加锁事务中已确认存在的菜单
     * @return 菜单资料和数据库维护的 UTC 审计时间
     */
    private MenuVO view(SysMenu menu) {
        return MenuVO.builder()
                .menuId(menu.getMenuId())
                .parentId(menu.getParentId())
                .menuCode(menu.getMenuCode())
                .menuName(menu.getMenuName())
                .menuType(menu.getMenuType())
                .routeName(menu.getRouteName())
                .path(menu.getPath())
                .component(menu.getComponent())
                .icon(menu.getIcon())
                .permissionId(menu.getPermissionId())
                .sortOrder(menu.getSortOrder())
                .isVisible(menu.getIsVisible())
                .keepAlive(menu.getKeepAlive())
                .status(menu.getStatus())
                .createTime(menu.getCreateTime())
                .updateTime(menu.getUpdateTime())
                .build();
    }

    /**
     * 在结构保护锁下验证整批叶子，关联清理与数据库审计共同提交。
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @OperationLog(type = OperationLogType.BATCH_DELETE, target = "sys:menu", permission = "sys:menu:delete")
    public void deleteBatch(List<BatchItemDTO> items) {
        // 1. 锁定菜单结构检查点及受影响用户，防止并发修改菜单树。
        if (userMapper.lockAdminGuard() == null) {
            throw new BusinessException(HttpStatus.SERVICE_UNAVAILABLE.value(), ErrorCode.SERVICE_UNAVAILABLE, AccessManagementMessages.MENU_CHECKPOINT_MISSING);
        }
        requireAdmin("sys:menu:delete");
        var sorted = BatchUtils.sorted(items);
        List<Long> ids = sorted.stream().map(item -> IdUtils.parse(item.getId())).toList();
        Set<Long> affected = new TreeSet<>(menuMapper.userIds(ids));
        affected.add(sessionManager.currentUserId());
        for (long id : affected) {
            userMapper.lockById(id);
        }

        // 2. 逐条锁定菜单，复核权限、版本并确认不存在未删除的子节点。
        Map<Long, SysMenu> nodes = new LinkedHashMap<>();
        menuMapper.allMenus().forEach(node -> nodes.put(node.getMenuId(), node));
        for (var item : sorted) {
            long menuId = IdUtils.parse(item.getId());
            SysMenu menu = menuMapper.lockById(menuId);
            requireAdmin("sys:menu:delete");
            menu = requireMenu(menu);
            checkRevision(menu, item.getRevision());
            if (nodes.values().stream().anyMatch(node -> Long.valueOf(menuId).equals(node.getParentId()))) {
                throw new BusinessException(HttpStatus.CONFLICT.value(), ErrorCode.RESOURCE_IN_USE, AccessManagementMessages.MENU_HAS_CHILDREN);
            }
        }

        // 3. 全部校验通过后先清理角色的菜单关联，再删菜单。
        for (long id : ids) {
            menuMapper.deleteRoleMenus(id);
            menuMapper.deleteById(id);
        }
    }

    /**
     * 批量切换菜单状态，持有结构保护锁，保留树结构、访问权限及角色关联。
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @OperationLog(type = OperationLogType.BATCH_STATUS, target = "sys:menu", permission = "sys:menu:update")
    public BatchVersionsVO changeStatusBatch(List<BatchItemDTO> items, int status) {
        // 1. 锁定菜单结构检查点，收集受影响分支用户并按 ID 升序加锁。
        if (userMapper.lockAdminGuard() == null) {
            throw new BusinessException(HttpStatus.SERVICE_UNAVAILABLE.value(), ErrorCode.SERVICE_UNAVAILABLE, AccessManagementMessages.MENU_CHECKPOINT_MISSING);
        }
        requireAdmin("sys:menu:update");
        Map<Long, SysMenu> nodes = new LinkedHashMap<>();
        menuMapper.allMenus().forEach(node -> nodes.put(node.getMenuId(), node));
        Set<Long> branchIds = new TreeSet<>();
        for (BatchItemDTO item : items) {
            branchIds.addAll(descendants(IdUtils.parse(item.getId()), nodes));
        }
        Set<Long> affected = new TreeSet<>(menuMapper.userIds(List.copyOf(branchIds)));
        affected.add(sessionManager.currentUserId());
        for (long userId : affected) {
            userMapper.lockById(userId);
        }

        // 2. 按 ID 升序锁定全部目标菜单并校验版本。
        List<SysMenu> rows = new ArrayList<>();
        for (BatchItemDTO item : BatchUtils.sorted(items)) {
            SysMenu row = menuMapper.lockById(IdUtils.parse(item.getId()));
            requireAdmin("sys:menu:update");
            row = requireMenu(row);
            checkRevision(row, item.getRevision());
            rows.add(row);
        }

        // 3. 批量更新状态并按原请求顺序返回新版本。
        Map<Long, String> versions = new HashMap<>();
        for (SysMenu row : rows) {
            if (row.getStatus() != status) {
                menuMapper.updateStatus(row.getMenuId(), status);
                row.setStatus(status);
            }
            versions.put(row.getMenuId(), profile(row).getRevision());
        }
        return BatchUtils.versions(items, versions);
    }

    /** 查询完整排序。 */
    @Override
    public ResourceVersion<List<ManualOrderRow>> manualOrder(Long parentId) {
        requireAdmin("sys:menu:query");
        requireAdmin("sys:menu:update");
        return manualOrderService.snapshot(ManualOrderScope.MENU, parentId);
    }

    /** 保存排序，沿用现有写入权限、审计和缓存。 */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @OperationLog(type = OperationLogType.SORT_ORDER, target = "sys:menu", permission = "sys:menu:update")
    public void saveManualOrder(Long parentId, List<String> orderedIds, String revision) {
        lockStructure(null);
        requireAdmin("sys:menu:update");
        manualOrderService.save(ManualOrderScope.MENU, parentId, orderedIds, revision,
                () -> requireAdmin("sys:menu:update"));
    }
}
