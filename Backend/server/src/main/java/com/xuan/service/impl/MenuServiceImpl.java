package com.xuan.service.impl;

import cn.hutool.core.collection.CollUtil;
import com.xuan.annotation.OperationLog;
import com.xuan.constant.AuthConstant;
import com.xuan.constant.ErrorCodeConstant;
import com.xuan.constant.MessageConstant;
import com.xuan.dto.MenuCreateDTO;
import com.xuan.dto.MenuUpdateDTO;
import com.xuan.entity.SysMenu;
import com.xuan.enumeration.ManualOrderScope;
import com.xuan.enumeration.OperationLogType;
import com.xuan.exception.BusinessException;
import com.xuan.handler.AdminGuard;
import com.xuan.mapper.AuthorizationMapper.MenuGrant;
import com.xuan.mapper.MenuMapper;
import com.xuan.mapper.PermissionMapper;
import com.xuan.service.IMenuService;
import com.xuan.utils.BatchUtils;
import com.xuan.vo.ManualOrderVO;
import com.xuan.vo.MenuNodeVO;
import com.xuan.vo.MenuVO;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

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

/** 菜单服务实现类，管理后台菜单树、显示状态和同级排序。 */
@Service
@RequiredArgsConstructor
public class MenuServiceImpl implements IMenuService {

    /** 这些键与 SQL 种子的前端注册约定一致，键存在不代表对应页面或业务已经实现。 */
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
    private final AdminGuard adminGuard;

    /** 查询完整后台菜单树，在同一个只读事务中先检查后台入口和查询权限，不按本人菜单范围筛选。 */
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

    /** 根据 ID 查询菜单详情，在同一个只读事务中先检查权限，禁用菜单也能管理。 */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public MenuVO detail(long menuId) {
        adminGuard.requireScope("sys:menu:query");
        SysMenu menu = menuMapper.selectById(menuId);
        return MenuVO.from(requireMenu(menu));
    }

    /** 创建菜单，检查上级菜单和访问权限，不自动关联角色。 */
    @Override
    @Transactional
    @OperationLog(type = OperationLogType.CREATE, target = "sys:menu", permission = "sys:menu:create")
    public MenuVO create(MenuCreateDTO request) {
        Map<Long, SysMenu> nodes = menuIndex();
        adminGuard.requireScope("sys:menu:create");

        // 只填写允许创建的菜单字段。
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

        // 校验字段、访问权限和上级菜单类型，避免插入无效节点。
        validateFields(menu);
        validateChain(menu, nodes);

        // 保存菜单并回查数据库生成的时间。
        menuMapper.insert(menu);
        SysMenu created = menuMapper.selectById(menu.getMenuId());
        return MenuVO.from(created);
    }

    /** 更新菜单，检查移动或改类型后整条分支是否仍符合层级规则。 */
    @Override
    @Transactional
    @OperationLog(type = OperationLogType.UPDATE, target = "sys:menu", permission = "sys:menu:update", targetIdArgument = 0)
    public MenuVO update(long menuId, MenuUpdateDTO request) {
        Map<Long, SysMenu> nodes = menuIndex();
        adminGuard.requireScope("sys:menu:update");
        SysMenu menu = requireMenu(nodes.get(menuId));

        // 只替换可编辑字段，保留菜单编码和启用状态。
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

        // 把修改后的菜单放回树中，检查本节点及所有后代是否成环或挂错父节点。
        validateFields(menu);
        nodes.put(menuId, menu);
        for (long id : descendants(menuId, nodes)) {
            validateChain(nodes.get(id), nodes);
        }

        // 保存菜单并保留角色关联，下次查询时按新结构计算可见菜单。
        menuMapper.updateMenu(menu);
        SysMenu updated = menuMapper.selectById(menuId);
        return MenuVO.from(updated);
    }

    /** 批量删除叶子菜单，在同一事务中清理角色菜单关联。 */
    @Override
    @Transactional
    @OperationLog(type = OperationLogType.BATCH_DELETE, target = "sys:menu", permission = "sys:menu:delete")
    public void deleteBatch(List<String> items) {
        adminGuard.requireScope("sys:menu:delete");
        List<Long> ids = BatchUtils.ids(items);

        Map<Long, SysMenu> nodes = menuIndex();
        for (long menuId : ids) {
            requireMenu(nodes.get(menuId));
            if (nodes.values().stream().anyMatch(node -> Long.valueOf(menuId).equals(node.getParentId()))) {
                throw new BusinessException(HttpStatus.CONFLICT.value(), ErrorCodeConstant.RESOURCE_IN_USE, MessageConstant.MENU_HAS_CHILDREN);
            }
        }

        // 全部校验通过后先清理角色的菜单关联，再删菜单。
        for (long id : ids) {
            menuMapper.deleteRoleMenus(id);
            menuMapper.deleteById(id);
        }
    }

    /** 批量切换菜单状态，保留树结构、访问权限及角色关联。 */
    @Override
    @Transactional
    @OperationLog(type = OperationLogType.BATCH_STATUS, target = "sys:menu", permission = "sys:menu:update")
    public void changeStatusBatch(List<String> items, int status) {
        adminGuard.requireScope("sys:menu:update");
        Map<Long, SysMenu> nodes = menuIndex();
        for (long id : BatchUtils.ids(items)) {
            SysMenu row = requireMenu(nodes.get(id));
            if (row.getStatus() != status) {
                menuMapper.updateStatus(row.getMenuId(), status);
                row.setStatus(status);
            }
        }
    }

    /** 查询同一父菜单下的完整排序。 */
    @Override
    public List<ManualOrderVO> manualOrder(Long parentId) {
        adminGuard.requireScope("sys:menu:query");
        adminGuard.requireScope("sys:menu:update");
        return manualOrderService.snapshot(ManualOrderScope.MENU, parentId);
    }

    /** 保存同级菜单排序，检查修改权限。 */
    @Override
    @Transactional
    @OperationLog(type = OperationLogType.SORT_ORDER, target = "sys:menu", permission = "sys:menu:update")
    public void saveManualOrder(Long parentId, List<String> orderedIds) {
        adminGuard.requireScope("sys:menu:update");

        manualOrderService.save(ManualOrderScope.MENU, parentId, orderedIds);
    }

    /** 读取所有菜单，包括隐藏和禁用的节点。 */
    private Map<Long, SysMenu> menuIndex() {
        Map<Long, SysMenu> nodes = new LinkedHashMap<>();
        menuMapper.allMenus().forEach(node -> nodes.put(node.getMenuId(), node));
        return nodes;
    }

    /** 查询目标菜单及全部下级菜单，供类型变更检查，记录已访问节点防止循环。 */
    private List<Long> descendants(long menuId, Map<Long, SysMenu> nodes) {
        // 建立父菜单到子菜单的索引
        Map<Long, List<Long>> children = new HashMap<>();
        for (SysMenu node : nodes.values()) {
            children.computeIfAbsent(node.getParentId(), key -> new ArrayList<>()).add(node.getMenuId());
        }
        // 逐层查找并去重后代菜单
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

    /** 检查字段组合、前端允许的键和访问权限是否存在；禁用权限也可保留，不能因此自动放行。 */
    private void validateFields(SysMenu menu) {
        boolean button = AuthConstant.MENU_BUTTON.equals(menu.getMenuType());
        boolean directory = AuthConstant.MENU_DIRECTORY.equals(menu.getMenuType());
        if (button && (menu.getRouteName() != null || menu.getPath() != null || menu.getComponent() != null)) {
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCodeConstant.VALIDATION_ERROR, MessageConstant.BUTTON_ROUTE_NOT_ALLOWED);
        }
        if (button && menu.getIsVisible() != 0) {
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCodeConstant.VALIDATION_ERROR, MessageConstant.BUTTON_NAVIGATION_NOT_ALLOWED);
        }
        if (!button && (menu.getRouteName() == null || menu.getPath() == null)) {
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCodeConstant.VALIDATION_ERROR, MessageConstant.MENU_ROUTE_REQUIRED);
        }
        // 核对组件、页面选项和图标
        if (!button && !COMPONENTS.contains(menu.getComponent() == null ? "" : menu.getComponent())) {
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCodeConstant.VALIDATION_ERROR, MessageConstant.INVALID_PAGE_COMPONENT);
        }
        if (!AuthConstant.MENU_PAGE.equals(menu.getMenuType()) && menu.getKeepAlive() != 0) {
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCodeConstant.VALIDATION_ERROR, MessageConstant.PAGE_ONLY_CACHING);
        }
        if (menu.getIcon() != null && !ICONS.contains(menu.getIcon())) {
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCodeConstant.VALIDATION_ERROR, MessageConstant.INVALID_MENU_ICON);
        }
        // 区分目录与操作项的权限要求
        if (directory && menu.getPermissionId() != null) {
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCodeConstant.VALIDATION_ERROR, MessageConstant.DIRECTORY_PERMISSION_NOT_ALLOWED);
        }
        if (!directory && (menu.getPermissionId() == null || permissionMapper.selectById(menu.getPermissionId()) == null)) {
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCodeConstant.VALIDATION_ERROR, MessageConstant.MENU_PERMISSION_REQUIRED);
        }
        if (!button) {
            validatePath(menu.getPath());
        }
    }

    /** 内部路由只收 ASCII，解码后也要查，协议、父目录、查询、片段、反斜线和控制字符都拒绝。 */
    private void validatePath(String path) {
        // 先解码，拒绝无效转义
        String decoded;
        try {
            decoded = URI.create(path).getPath();
        } catch (IllegalArgumentException exception) {
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCodeConstant.VALIDATION_ERROR, MessageConstant.INVALID_INTERNAL_ROUTE_PATH);
        }
        // 同时检查原路径和解码后的路径
        for (String value : Arrays.asList(path, decoded)) {
            if (value == null || !value.startsWith("/") || value.startsWith("//") || value.contains("..")
                    || value.contains("\\") || value.contains(":") || value.contains("?") || value.contains("#")
                    || value.chars().anyMatch(character -> character < 33 || character > 126)) {
                throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCodeConstant.VALIDATION_ERROR, MessageConstant.INVALID_MENU_ROUTE_PATH);
            }
        }
    }

    /** 检查全部上级菜单及父菜单类型；启停不影响结构规则，不要求父菜单启用。 */
    private void validateChain(SysMenu menu, Map<Long, SysMenu> nodes) {
        Set<Long> seen = new HashSet<>();
        SysMenu node = menu;
        while (true) {
            // 拒绝循环引用和无父级的按钮
            if (!seen.add(node.getMenuId())) {
                throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCodeConstant.VALIDATION_ERROR, MessageConstant.MENU_CYCLE);
            }
            if (node.getParentId() == null) {
                if (AuthConstant.MENU_BUTTON.equals(node.getMenuType())) {
                    throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCodeConstant.VALIDATION_ERROR, MessageConstant.BUTTON_REQUIRES_PAGE);
                }
                return;
            }
            SysMenu parent = nodes.get(node.getParentId());
            String parentType = AuthConstant.MENU_BUTTON.equals(node.getMenuType()) ? AuthConstant.MENU_PAGE : AuthConstant.MENU_DIRECTORY;
            if (parent == null || !parentType.equals(parent.getMenuType())) {
                throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCodeConstant.VALIDATION_ERROR, MessageConstant.INVALID_MENU_PARENT);
            }
            node = parent;
        }
    }

    /** 调用方要在同一个只读事务中查询，节点已按排序值和 ID 排好，这里逐层组装完整树。 */
    private List<MenuNodeVO> build(Long parentId, Map<Long, List<MenuGrant>> children) {
        List<MenuNodeVO> result = new ArrayList<>();
        for (MenuGrant node : children.getOrDefault(parentId, List.of())) {
            result.add(MenuNodeVO.from(node, build(node.getMenuId(), children)));
        }
        return result;
    }

    /** 检查菜单是否存在，禁用菜单也允许查询。 */
    private SysMenu requireMenu(SysMenu menu) {
        if (menu == null) {
            throw new BusinessException(HttpStatus.NOT_FOUND.value(), ErrorCodeConstant.NOT_FOUND, MessageConstant.MENU_NOT_FOUND);
        }
        return menu;
    }
}
