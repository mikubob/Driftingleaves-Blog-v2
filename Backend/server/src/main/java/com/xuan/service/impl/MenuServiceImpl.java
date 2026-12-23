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

/**
 * 菜单服务实现类
 * 维护菜单树和同级顺序，保存前校验组件路由并防止父子节点形成循环。
 */
@Service
@RequiredArgsConstructor
public class MenuServiceImpl implements IMenuService {

    /**
     * 允许绑定的前端页面组件标识集合
     * 与初始化 SQL 种子中的前端注册约定保持一致，键存在不代表对应页面或业务已实现
     */
    private static final Set<String> COMPONENTS = Set.of("Layout", "content/article/index", "content/category/index",
            "content/tag/index", "content/comment/index", "content/link/index", "content/file/index",
            "content/message/index", "content/music/index", "content/rss/index", "system/user/index",
            "system/role/index", "system/menu/index", "system/permission/index", "system/config/index",
            "system/log/index", "home/profile/index", "home/social/index", "cv/experience/index", "cv/skill/index",
            "statistics/overview/index", "statistics/visitor/index", "statistics/view/index");

    /**
     * 允许使用的后台菜单图标名称白名单
     */
    private static final Set<String> ICONS = Set.of("document", "setting", "home", "chart", "folder", "tag", "chat",
            "link", "picture", "music", "mail", "user", "lock", "menu", "key");

    /**
     * 通用手动排序服务，用于查询和保存同一父菜单下的同级顺序
     */
    private final ManualOrderService manualOrderService;

    /**
     * 菜单数据访问层，负责菜单节点及角色菜单关联的持久化操作
     */
    private final MenuMapper menuMapper;

    /**
     * 权限数据访问层，用于在校验页面与按钮菜单时确认绑定的权限项存在
     */
    private final PermissionMapper permissionMapper;

    /**
     * 后台权限守卫，用于校验菜单查询、新增、更新和删除权限
     */
    private final AdminGuard adminGuard;

    /**
     * 查询完整的后台菜单树
     * 在同一个只读事务中先校验后台查询权限，返回全部节点不按本人菜单范围过滤
     *
     * @return 按排序值与 ID 组装好的完整后台菜单树
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public List<MenuNodeVO> tree() {
        // 1. 校验后台菜单查询权限，并按父菜单 ID 分组建立子节点索引
        adminGuard.requireScope("sys:menu:query");
        Map<Long, List<MenuGrant>> children = new HashMap<>();
        for (MenuGrant node : menuMapper.allMenus()) {
            children.computeIfAbsent(node.getParentId(), key -> new ArrayList<>()).add(node);
        }

        // 2. 从根节点递归构建完整菜单树返回
        return build(null, children);
    }

    /**
     * 根据 ID 查询单个菜单详情
     * 在同一个只读事务中先校验查询权限，禁用状态的菜单也允许管理查看
     *
     * @param menuId 菜单 ID
     * @return 菜单详情视图
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public MenuVO detail(long menuId) {
        adminGuard.requireScope("sys:menu:query");
        SysMenu menu = menuMapper.selectById(menuId);
        return MenuVO.from(requireMenu(menu));
    }

    /**
     * 创建新的后台菜单节点
     * 校验字段规则、访问权限绑定及上级菜单层级关系，创建后不自动关联角色
     *
     * @param request 菜单创建参数
     * @return 创建后的菜单详情视图
     */
    @Override
    @Transactional
    @OperationLog(type = OperationLogType.CREATE, target = "sys:menu", permission = "sys:menu:create")
    public MenuVO create(MenuCreateDTO request) {
        // 1. 加载现有全量菜单索引并校验创建权限
        Map<Long, SysMenu> nodes = menuIndex();
        adminGuard.requireScope("sys:menu:create");

        // 2. 仅拷贝允许创建时写入的菜单字段，构建待保存实体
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

        // 3. 校验字段组合、权限绑定与父子层级合法性，避免插入无效节点
        validateFields(menu);
        validateChain(menu, nodes);

        // 4. 插入菜单记录并回查数据库生成字段后返回
        menuMapper.insert(menu);
        SysMenu created = menuMapper.selectById(menu.getMenuId());
        return MenuVO.from(created);
    }

    /**
     * 更新指定菜单节点信息
     * 若移动父节点或变更菜单类型，会重新校验本节点及全部后代分支是否成环或违反父子类型规则
     *
     * @param menuId 菜单 ID
     * @param request 菜单更新参数
     * @return 更新后的菜单详情视图
     */
    @Override
    @Transactional
    @OperationLog(type = OperationLogType.UPDATE, target = "sys:menu", permission = "sys:menu:update", targetIdArgument = 0)
    public MenuVO update(long menuId, MenuUpdateDTO request) {
        // 1. 加载全量菜单索引、校验更新权限并确认目标菜单存在
        Map<Long, SysMenu> nodes = menuIndex();
        adminGuard.requireScope("sys:menu:update");
        SysMenu menu = requireMenu(nodes.get(menuId));

        // 2. 仅替换允许编辑的菜单属性，保留原有菜单编码与启用状态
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

        // 3. 校验当前字段规则，并将修改后的节点放回树中逐一校验本节点及全部后代的层级链
        validateFields(menu);
        nodes.put(menuId, menu);
        for (long id : descendants(menuId, nodes)) {
            validateChain(nodes.get(id), nodes);
        }

        // 4. 持久化更新并保留既有角色关联，回查最新记录返回
        menuMapper.updateMenu(menu);
        SysMenu updated = menuMapper.selectById(menuId);
        return MenuVO.from(updated);
    }

    /**
     * 批量删除叶子菜单节点
     * 全部目标均存在且无子节点时，在同一事务内先清理角色菜单关联再删除菜单
     *
     * @param items 待删除的菜单 ID 列表
     */
    @Override
    @Transactional
    @OperationLog(type = OperationLogType.BATCH_DELETE, target = "sys:menu", permission = "sys:menu:delete")
    public void deleteBatch(List<String> items) {
        // 1. 校验删除权限并解析排序目标菜单 ID
        adminGuard.requireScope("sys:menu:delete");
        List<Long> ids = BatchUtils.ids(items);

        // 2. 逐项确认菜单存在且不存在任何下级子节点，避免误删非叶子节点
        Map<Long, SysMenu> nodes = menuIndex();
        for (long menuId : ids) {
            requireMenu(nodes.get(menuId));
            if (nodes.values().stream().anyMatch(node -> Long.valueOf(menuId).equals(node.getParentId()))) {
                throw new BusinessException(HttpStatus.CONFLICT.value(), ErrorCodeConstant.RESOURCE_IN_USE, MessageConstant.MENU_HAS_CHILDREN);
            }
        }

        // 3. 全部校验通过后，先解除角色菜单关联再删除菜单本体
        for (long id : ids) {
            menuMapper.deleteRoleMenus(id);
            menuMapper.deleteById(id);
        }
    }

    /**
     * 批量切换菜单启用或禁用状态
     * 仅变更状态字段，保留原有树结构、权限绑定及角色关联关系
     *
     * @param items 待切换状态的菜单 ID 列表
     * @param status 目标状态值
     */
    @Override
    @Transactional
    @OperationLog(type = OperationLogType.BATCH_STATUS, target = "sys:menu", permission = "sys:menu:update")
    public void changeStatusBatch(List<String> items, int status) {
        // 1. 校验更新权限并加载全量菜单索引
        adminGuard.requireScope("sys:menu:update");
        Map<Long, SysMenu> nodes = menuIndex();

        // 2. 逐项确认菜单存在并仅更新状态发生变化的记录
        for (long id : BatchUtils.ids(items)) {
            SysMenu row = requireMenu(nodes.get(id));
            if (row.getStatus() != status) {
                menuMapper.updateStatus(row.getMenuId(), status);
                row.setStatus(status);
            }
        }
    }

    /**
     * 查询同一父菜单下的完整同级排序快照
     * 要求同时具备菜单查询与修改权限
     *
     * @param parentId 父菜单 ID，查询顶层菜单时传 null
     * @return 同级菜单排序项列表
     */
    @Override
    public List<ManualOrderVO> manualOrder(Long parentId) {
        adminGuard.requireScope("sys:menu:query");
        adminGuard.requireScope("sys:menu:update");
        return manualOrderService.snapshot(ManualOrderScope.MENU, parentId);
    }

    /**
     * 保存同一父菜单下的同级手动排序结果
     *
     * @param parentId 父菜单 ID，调整顶层菜单顺序时传 null
     * @param orderedIds 按新顺序排列的完整同级菜单 ID 列表
     */
    @Override
    @Transactional
    @OperationLog(type = OperationLogType.SORT_ORDER, target = "sys:menu", permission = "sys:menu:update")
    public void saveManualOrder(Long parentId, List<String> orderedIds) {
        adminGuard.requireScope("sys:menu:update");

        manualOrderService.save(ManualOrderScope.MENU, parentId, orderedIds);
    }

    /**
     * 读取全量菜单节点并按菜单 ID 建立索引映射
     * 包含隐藏与禁用状态的全部节点，供层级校验与批量操作使用
     *
     * @return 以菜单 ID 为键的有序节点映射
     */
    private Map<Long, SysMenu> menuIndex() {
        Map<Long, SysMenu> nodes = new LinkedHashMap<>();
        menuMapper.allMenus().forEach(node -> nodes.put(node.getMenuId(), node));
        return nodes;
    }

    /**
     * 广度优先收集目标菜单及其全部下级后代节点 ID
     * 通过已访问集合防止异常成环导致死循环，供节点移动或类型变更后的整棵子树校验使用
     *
     * @param menuId 起始菜单 ID
     * @param nodes 全量菜单节点索引
     * @return 包含自身与全部后代的有序菜单 ID 列表
     */
    private List<Long> descendants(long menuId, Map<Long, SysMenu> nodes) {
        // 1. 建立父菜单到直接子菜单 ID 列表的邻接索引
        Map<Long, List<Long>> children = new HashMap<>();
        for (SysMenu node : nodes.values()) {
            children.computeIfAbsent(node.getParentId(), key -> new ArrayList<>()).add(node.getMenuId());
        }

        // 2. 逐层遍历并去重收集目标节点及所有后代节点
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
     * 校验菜单类型与路由、组件、缓存、图标及权限绑定之间的组合规则
     * 允许保留对已禁用权限的绑定，具体鉴权时不会因绑定存在而放行
     *
     * @param menu 待校验的菜单实体
     */
    private void validateFields(SysMenu menu) {
        // 1. 区分按钮与导航菜单，校验路由名称、路径及可见性限制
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

        // 2. 校验前端组件白名单、仅页面允许缓存限制以及图标白名单
        if (!button && !COMPONENTS.contains(menu.getComponent() == null ? "" : menu.getComponent())) {
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCodeConstant.VALIDATION_ERROR, MessageConstant.INVALID_PAGE_COMPONENT);
        }
        if (!AuthConstant.MENU_PAGE.equals(menu.getMenuType()) && menu.getKeepAlive() != 0) {
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCodeConstant.VALIDATION_ERROR, MessageConstant.PAGE_ONLY_CACHING);
        }
        if (menu.getIcon() != null && !ICONS.contains(menu.getIcon())) {
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCodeConstant.VALIDATION_ERROR, MessageConstant.INVALID_MENU_ICON);
        }

        // 3. 校验权限绑定规则：目录不允许绑定权限，页面和按钮必须绑定存在的权限记录
        if (directory && menu.getPermissionId() != null) {
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCodeConstant.VALIDATION_ERROR, MessageConstant.DIRECTORY_PERMISSION_NOT_ALLOWED);
        }
        if (!directory && (menu.getPermissionId() == null || permissionMapper.selectById(menu.getPermissionId()) == null)) {
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCodeConstant.VALIDATION_ERROR, MessageConstant.MENU_PERMISSION_REQUIRED);
        }

        // 4. 对非按钮节点校验内部路由路径安全性
        if (!button) {
            validatePath(menu.getPath());
        }
    }

    /**
     * 校验内部路由路径格式与安全性
     * 仅允许可打印 ASCII 字符，同时检查原始路径与 URI 解码后路径，拒绝协议、父目录跳转、查询串、锚点与反斜线
     *
     * @param path 待校验的菜单路由路径
     */
    private void validatePath(String path) {
        // 1. 解析并解码 URI 路径，拒绝包含非法转义序列的地址
        String decoded;
        try {
            decoded = URI.create(path).getPath();
        } catch (IllegalArgumentException exception) {
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCodeConstant.VALIDATION_ERROR, MessageConstant.INVALID_INTERNAL_ROUTE_PATH);
        }

        // 2. 同时对原始路径与解码路径检查前导斜杠、危险字符及可见 ASCII 字符范围
        for (String value : Arrays.asList(path, decoded)) {
            if (value == null || !value.startsWith("/") || value.startsWith("//") || value.contains("..")
                    || value.contains("\\") || value.contains(":") || value.contains("?") || value.contains("#")
                    || value.chars().anyMatch(character -> character < 33 || character > 126)) {
                throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCodeConstant.VALIDATION_ERROR, MessageConstant.INVALID_MENU_ROUTE_PATH);
            }
        }
    }

    /**
     * 沿祖先链校验菜单是否存在循环引用以及各级父菜单类型是否合法
     * 节点启停状态不影响结构校验规则，不要求父菜单必须处于启用状态
     *
     * @param menu 待校验的起始菜单节点
     * @param nodes 全量菜单节点索引
     */
    private void validateChain(SysMenu menu, Map<Long, SysMenu> nodes) {
        Set<Long> seen = new HashSet<>();
        SysMenu node = menu;
        while (true) {
            // 1. 检测祖先链中是否出现重复节点，防止菜单成环
            if (!seen.add(node.getMenuId())) {
                throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCodeConstant.VALIDATION_ERROR, MessageConstant.MENU_CYCLE);
            }

            // 2. 到达顶层节点时，按钮必须挂在页面下，不能作为顶级菜单
            if (node.getParentId() == null) {
                if (AuthConstant.MENU_BUTTON.equals(node.getMenuType())) {
                    throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCodeConstant.VALIDATION_ERROR, MessageConstant.BUTTON_REQUIRES_PAGE);
                }
                return;
            }

            // 3. 校验直接父菜单存在且类型匹配：按钮归属页面，目录和页面归属目录
            SysMenu parent = nodes.get(node.getParentId());
            String parentType = AuthConstant.MENU_BUTTON.equals(node.getMenuType()) ? AuthConstant.MENU_PAGE : AuthConstant.MENU_DIRECTORY;
            if (parent == null || !parentType.equals(parent.getMenuType())) {
                throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCodeConstant.VALIDATION_ERROR, MessageConstant.INVALID_MENU_PARENT);
            }
            node = parent;
        }
    }

    /**
     * 递归组装菜单树视图
     * 调用方需在同一个只读事务中完成查询，输入分组已按排序值与 ID 排好序
     *
     * @param parentId 当前层级的父菜单 ID，顶层传 null
     * @param children 按父菜单 ID 分组的子节点映射
     * @return 当前层级组装好的菜单树节点列表
     */
    private List<MenuNodeVO> build(Long parentId, Map<Long, List<MenuGrant>> children) {
        List<MenuNodeVO> result = new ArrayList<>();
        for (MenuGrant node : children.getOrDefault(parentId, List.of())) {
            result.add(MenuNodeVO.from(node, build(node.getMenuId(), children)));
        }
        return result;
    }

    /**
     * 校验菜单记录是否存在，禁用状态的菜单也允许管理查询
     *
     * @param menu 查询到的菜单实体
     * @return 非空的菜单实体
     */
    private SysMenu requireMenu(SysMenu menu) {
        if (menu == null) {
            throw new BusinessException(HttpStatus.NOT_FOUND.value(), ErrorCodeConstant.NOT_FOUND, MessageConstant.MENU_NOT_FOUND);
        }
        return menu;
    }
}
