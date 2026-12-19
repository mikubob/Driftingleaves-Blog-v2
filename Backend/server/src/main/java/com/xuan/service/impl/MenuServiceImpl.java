package com.xuan.service.impl;

import cn.hutool.core.collection.CollUtil;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.xuan.annotation.OperationLog;
import com.xuan.constant.AccessManagementMessages;
import com.xuan.constant.AuthConstant;
import com.xuan.constant.ErrorCode;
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
import com.xuan.security.AdminGuard;
import com.xuan.service.IMenuService;
import com.xuan.service.ManualOrderService;
import com.xuan.session.SessionManager;
import com.xuan.utils.BatchUtils;
import com.xuan.utils.IdUtils;
import com.xuan.utils.RevisionUtils;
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
 * 菜单服务实现类，管理后台菜单树、显示状态和同级排序。
 * 菜单与角色授权共用保护锁，先锁相关用户再锁目标菜单，删除时在同一事务清理角色菜单关联。
 * 菜单变化不撤销接口权限或用户会话。
 */
@Service
@RequiredArgsConstructor
public class MenuServiceImpl extends ServiceImpl<MenuMapper, SysMenu> implements IMenuService {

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

    private final ManualOrderService manualOrderService;
    private final MenuMapper menuMapper;
    private final PermissionMapper permissionMapper;
    private final UserMapper userMapper;
    private final AdminGuard adminGuard;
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
        adminGuard.requireScope("sys:menu:query");
        Map<Long, List<MenuGrant>> children = new HashMap<>();
        for (MenuGrant node : menuMapper.allMenus()) {
            children.computeIfAbsent(node.getParentId(), key -> new ArrayList<>()).add(node);
        }
        return build(null, children);
    }

    /**
     * 根据 ID 查询菜单详情及版本，在同一个只读事务中先检查权限，禁用菜单也能管理。
     *
     * @param menuId 目标菜单
     * @return 详情与带引号版本；不存在返回 404
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public MenuProfileVO detail(long menuId) {
        adminGuard.requireScope("sys:menu:query");
        SysMenu menu = menuMapper.selectById(menuId);
        return profile(requireMenu(menu));
    }

    /**
     * 创建菜单，检查上级菜单和访问权限，不自动关联角色。
     *
     * @param request 已经格式校验和默认值处理的创建字段
     * @return 回查数据库审计时间的菜单；校验或唯一冲突整笔回滚
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @OperationLog(type = OperationLogType.CREATE, target = "sys:menu", permission = "sys:menu:create")
    public MenuVO create(MenuCreateDTO request) {
        // 1. 先拿保护锁和操作者锁，等锁后再查创建权限。
        Map<Long, SysMenu> nodes = lockStructure();
        adminGuard.lockActorAndRequireScope("sys:menu:create");

        // 2. 只填写允许创建的菜单字段。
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

        // 3. 校验字段、访问权限和上级菜单类型，避免插入无效节点。
        validateFields(menu);
        validateChain(menu, nodes);

        // 4. 保存菜单并回查数据库生成的时间。
        menuMapper.insert(menu);
        SysMenu created = menuMapper.selectById(menu.getMenuId());
        return view(created);
    }

    /**
     * 更新菜单，检查移动或改类型后整条分支是否仍符合层级规则。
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
        Map<Long, SysMenu> nodes = lockStructure();
        lockUsers(menuMapper.userIds(descendants(menuId, nodes)));
        SysMenu menu = lockMenu(menuId, "sys:menu:update", revision);

        // 2. 只替换可编辑字段，保留菜单编码和启用状态。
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

        // 3. 把修改后的菜单放回树中，检查本节点及所有后代是否成环或挂错父节点。
        validateFields(menu);
        nodes.put(menuId, menu);
        for (long id : descendants(menuId, nodes)) {
            validateChain(nodes.get(id), nodes);
        }

        // 4. 保存菜单并保留角色关联，下次查询时按新结构计算可见菜单。
        menuMapper.updateMenu(menu);
        SysMenu updated = menuMapper.selectById(menuId);
        return profile(updated);
    }

    /**
     * 批量删除叶子菜单，在同一事务中清理角色菜单关联。
     *
     * @param items 待操作的菜单 ID 及各自的详情版本
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @OperationLog(type = OperationLogType.BATCH_DELETE, target = "sys:menu", permission = "sys:menu:delete")
    public void deleteBatch(List<BatchItemDTO> items) {
        // 1. 锁定菜单结构检查点及受影响用户，防止并发修改菜单树。
        lockMenuGuard();
        adminGuard.requireScope("sys:menu:delete");
        List<BatchItemDTO> sorted = BatchUtils.sorted(items);
        List<Long> ids = sorted.stream().map(item -> IdUtils.parse(item.getId())).toList();
        lockUsers(menuMapper.userIds(ids));

        // 2. 逐个锁菜单并复核权限和版本。只要还有子节点，即使同批选中也不能删。
        Map<Long, SysMenu> nodes = menuIndex();
        for (BatchItemDTO item : sorted) {
            long menuId = IdUtils.parse(item.getId());
            lockMenu(menuId, "sys:menu:delete", item.getRevision());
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
     *
     * @param items 待操作的菜单 ID 及各自的详情版本
     * @param status 目标启用状态
     * @return 按请求顺序排列的目标 ID 和新版本
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @OperationLog(type = OperationLogType.BATCH_STATUS, target = "sys:menu", permission = "sys:menu:update")
    public BatchVersionsVO changeStatusBatch(List<BatchItemDTO> items, int status) {
        // 1. 锁定菜单结构检查点，收集受影响分支用户并按 ID 升序加锁。
        lockMenuGuard();
        adminGuard.requireScope("sys:menu:update");
        Map<Long, SysMenu> nodes = menuIndex();
        Set<Long> branchIds = new TreeSet<>();
        for (BatchItemDTO item : items) {
            long menuId = IdUtils.parse(item.getId());
            branchIds.addAll(descendants(menuId, nodes));
        }
        lockUsers(menuMapper.userIds(List.copyOf(branchIds)));

        // 2. 按 ID 升序锁定全部目标菜单并校验版本。
        List<SysMenu> rows = new ArrayList<>();
        for (BatchItemDTO item : BatchUtils.sorted(items)) {
            rows.add(lockMenu(IdUtils.parse(item.getId()), "sys:menu:update", item.getRevision()));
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

    /**
     * 查询同一父菜单下的完整排序和版本。
     *
     * @param parentId 父菜单 ID，为空时表示顶级菜单
     * @return 完整同级菜单列表及排序版本
     */
    @Override
    public ResourceVersion<List<ManualOrderRow>> manualOrder(Long parentId) {
        adminGuard.requireScope("sys:menu:query");
        adminGuard.requireScope("sys:menu:update");
        return manualOrderService.snapshot(ManualOrderScope.MENU, parentId);
    }

    /**
     * 保存同级菜单排序，在排序服务等锁后再次检查修改权限。
     *
     * @param parentId 父菜单 ID，为空时表示顶级菜单
     * @param orderedIds 按新顺序排列的全部同级菜单 ID
     * @param revision 同级菜单排序版本
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @OperationLog(type = OperationLogType.SORT_ORDER, target = "sys:menu", permission = "sys:menu:update")
    public void saveManualOrder(Long parentId, List<String> orderedIds, String revision) {
        // 1. 锁住菜单结构和操作者，确认有权调整菜单顺序。
        lockStructure();
        adminGuard.lockActorAndRequireScope("sys:menu:update");

        // 2. 校验排序版本并保存，等锁后由排序服务再次调用权限检查。
        manualOrderService.save(ManualOrderScope.MENU, parentId, orderedIds, revision,
                () -> adminGuard.requireScope("sys:menu:update"));
    }

    /** 与角色授权共用结构锁，防止校验期间菜单层级或关联改变。 */
    private void lockMenuGuard() {
        if (userMapper.lockAdminGuard() == null) {
            throw new BusinessException(HttpStatus.SERVICE_UNAVAILABLE.value(),
                    ErrorCode.SERVICE_UNAVAILABLE, AccessManagementMessages.MENU_CHECKPOINT_MISSING);
        }
    }

    /**
     * 已持有用户锁。等待菜单行锁期间会话可能失效，先复核权限，再检查存在性与版本。
     *
     * @param menuId 目标菜单 ID
     * @param operation 本次操作权限码，SELF 也可管理全局菜单
     * @param revision 客户端提交的详情版本
     * @return 已锁定且版本一致的菜单
     */
    private SysMenu lockMenu(long menuId, String operation, String revision) {
        SysMenu menu = menuMapper.lockById(menuId);
        adminGuard.requireScope(operation);
        requireMenu(menu);
        RevisionUtils.check(profile(menu).getRevision(), revision, AccessManagementMessages.MENU_REVISION_CONFLICT);
        return menu;
    }

    /**
     * 先锁结构再读取整树，随后由调用方锁定操作者与涉及的分支用户。
     *
     * @return 结构锁保护下的菜单索引
     */
    private Map<Long, SysMenu> lockStructure() {
        lockMenuGuard();
        return menuIndex();
    }

    /**
     * 在结构锁内读取所有菜单，包括隐藏和禁用的节点。
     *
     * @return 按菜单 ID 索引的完整菜单树
     */
    private Map<Long, SysMenu> menuIndex() {
        Map<Long, SysMenu> nodes = new LinkedHashMap<>();
        menuMapper.allMenus().forEach(node -> nodes.put(node.getMenuId(), node));
        return nodes;
    }

    /**
     * 操作者可能也在关联用户中，统一去重后升序加锁，避免与角色授权交叉等待。
     *
     * @param userIds 受影响的用户 ID
     */
    private void lockUsers(List<Long> userIds) {
        Set<Long> ids = new TreeSet<>(userIds);
        ids.add(sessionManager.currentUserId());
        for (long id : ids) {
            userMapper.lockById(id);
        }
    }

    /**
     * 查询目标菜单及全部下级菜单，持有结构锁后使用，供关联用户加锁和类型变更检查，记录已访问节点防止循环。
     *
     * @param menuId 分支根 ID
     * @param nodes 已读取的整树
     * @return 包含根的去重 ID 集合，即使目标不存在也保留根以继续标准 404 流程
     */
    private List<Long> descendants(long menuId, Map<Long, SysMenu> nodes) {
        // 1. 建立父菜单到子菜单的索引
        Map<Long, List<Long>> children = new HashMap<>();
        for (SysMenu node : nodes.values()) {
            children.computeIfAbsent(node.getParentId(), key -> new ArrayList<>()).add(node.getMenuId());
        }
        // 2. 逐层查找并去重后代菜单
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
        // 1. 按菜单类型检查路由和显示设置
        boolean button = AuthConstant.MENU_BUTTON.equals(menu.getMenuType());
        boolean directory = AuthConstant.MENU_DIRECTORY.equals(menu.getMenuType());
        if (button && (menu.getRouteName() != null || menu.getPath() != null || menu.getComponent() != null)) {
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCode.VALIDATION_ERROR, AccessManagementMessages.BUTTON_ROUTE_NOT_ALLOWED);
        }
        if (button && menu.getIsVisible() != 0) {
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCode.VALIDATION_ERROR, AccessManagementMessages.BUTTON_NAVIGATION_NOT_ALLOWED);
        }
        if (!button && (menu.getRouteName() == null || menu.getPath() == null)) {
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCode.VALIDATION_ERROR, AccessManagementMessages.MENU_ROUTE_REQUIRED);
        }
        // 2. 核对组件、页面选项和图标
        if (!button && !COMPONENTS.contains(menu.getComponent() == null ? "" : menu.getComponent())) {
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCode.VALIDATION_ERROR, AccessManagementMessages.INVALID_PAGE_COMPONENT);
        }
        if (!AuthConstant.MENU_PAGE.equals(menu.getMenuType()) && menu.getKeepAlive() != 0) {
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCode.VALIDATION_ERROR, AccessManagementMessages.PAGE_ONLY_CACHING);
        }
        if (menu.getIcon() != null && !ICONS.contains(menu.getIcon())) {
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCode.VALIDATION_ERROR, AccessManagementMessages.INVALID_MENU_ICON);
        }
        // 3. 区分目录与操作项的权限要求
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
        // 1. 先解码，拒绝无效转义
        String decoded;
        try {
            decoded = URI.create(path).getPath();
        } catch (IllegalArgumentException exception) {
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCode.VALIDATION_ERROR, AccessManagementMessages.INVALID_INTERNAL_ROUTE_PATH);
        }
        // 2. 同时检查原路径和解码后的路径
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
            // 1. 拒绝循环引用和无父级的按钮
            if (!seen.add(node.getMenuId())) {
                throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCode.VALIDATION_ERROR, AccessManagementMessages.MENU_CYCLE);
            }
            if (node.getParentId() == null) {
                if (AuthConstant.MENU_BUTTON.equals(node.getMenuType())) {
                    throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCode.VALIDATION_ERROR, AccessManagementMessages.BUTTON_REQUIRES_PAGE);
                }
                return;
            }
            // 2. 按当前节点类型核对父级
            SysMenu parent = nodes.get(node.getParentId());
            String parentType = AuthConstant.MENU_BUTTON.equals(node.getMenuType()) ? AuthConstant.MENU_PAGE : AuthConstant.MENU_DIRECTORY;
            if (parent == null || !parentType.equals(parent.getMenuType())) {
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
     * 检查菜单是否存在，禁用菜单也允许查询。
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
                .revision(RevisionUtils.formatDigest(canonical))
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
}
