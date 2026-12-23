package com.xuan.handler;

import cn.dev33.satoken.context.SaHolder;
import cn.dev33.satoken.stp.StpInterface;
import com.xuan.constant.AuthConstant;
import com.xuan.constant.ErrorCodeConstant;
import com.xuan.constant.MessageConstant;
import com.xuan.exception.BusinessException;
import com.xuan.mapper.AuthorizationMapper;
import com.xuan.mapper.AuthorizationMapper.MenuGrant;
import com.xuan.service.impl.AuthorizationService;
import com.xuan.vo.CapabilitiesVO;
import com.xuan.vo.MenuNodeVO;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 用户授权与菜单树提供器 - 实现 Sa-Token 权限接口并负责实时数据范围核查与后台菜单树组装
 * 拦截器鉴权阶段依次复用单次请求级缓存与 Redis 授权缓存降低数据库压力；写操作数据范围复核始终直查数据库保证即时生效；同时维护系统固定权限清单与最后管理员保护集合。
 */
@Component
@RequiredArgsConstructor
public class AuthorizationProvider implements StpInterface {

    /**
     * 当前请求上下文缓存用户能力信息的存储键前缀
     */
    private static final String REQUEST_CAPABILITIES_PREFIX = "authz:capabilities:";

    /**
     * 参与「最后管理员保护」的初始化系统管理权限清单
     * 新增字典权限项不会自动加入该保护集合，避免误锁角色变更。
     */
    public static final List<String> ADMIN_PERMISSIONS = List.of(AuthConstant.PERM_ADMIN_ACCESS,
            "sys:user:query", "sys:user:create", "sys:user:update", "sys:user:assignRole",
            "sys:role:query", "sys:role:create", "sys:role:update", "sys:role:delete", "sys:role:grant",
            "sys:menu:query", "sys:menu:create", "sys:menu:update", "sys:menu:delete",
            "sys:permission:query", "sys:permission:create", "sys:permission:update", "sys:permission:delete");

    /**
     * 文章与文件查询接口绑定的固定内置权限集合
     * 受保护不可删除，但不纳入最后管理员保护名单。
     */
    public static final Set<String> ARTICLE_PERMISSIONS = Set.of("blog:article:query", "blog:article:create",
            "blog:article:update", "blog:article:publish", "blog:article:delete", "blog:article:restore", "blog:article:purge",
            "blog:file:query");

    /**
     * 分类与标签接口绑定的固定内置权限集合
     * 受保护不可删除，但不纳入最后管理员保护名单。
     */
    public static final Set<String> TAXONOMY_PERMISSIONS = Set.of("blog:category:query", "blog:category:create",
            "blog:category:update", "blog:category:delete", "blog:tag:query", "blog:tag:create",
            "blog:tag:update", "blog:tag:delete");

    /**
     * 评论与点赞互动接口绑定的固定内置权限集合
     * 受保护不可删除，但不扩大最后管理员保护名单。
     */
    public static final Set<String> INTERACTION_PERMISSIONS = Set.of("blog:comment:query", "blog:comment:review",
            "blog:comment:moderate", "blog:comment:create", "blog:comment:deleteOwn", "blog:article:like");

    /**
     * 友链与站点配置接口绑定的固定内置权限集合
     * 受保护不可删除，但不扩大最后管理员保护名单。
     */
    public static final Set<String> SITE_PERMISSIONS = Set.of("blog:link:query", "blog:link:create",
            "blog:link:update", "blog:link:delete", "blog:config:query", "blog:config:update");

    /**
     * 文件上传与删除接口绑定的固定内置权限集合
     * 受保护不可删除，但不增加最后管理员必须拥有的能力。
     */
    public static final Set<String> FILE_PERMISSIONS = Set.of("blog:file:upload", "blog:file:delete");

    /**
     * 扩展模块（站长资料、社交链接、简历、留言、音乐、RSS、访客、统计与审计日志）绑定的固定内置权限集合
     * 受保护不可删除，但不纳入最后管理员保护名单。
     */
    public static final Set<String> EXTENDED_PERMISSIONS = Set.of(
            "sys:user:delete",
            "site:ownerProfile:query",
            "site:ownerProfile:update",
            "home:social:query",
            "home:social:create",
            "home:social:update",
            "home:social:delete",
            "cv:experience:query",
            "cv:experience:create",
            "cv:experience:update",
            "cv:experience:delete",
            "cv:skill:query",
            "cv:skill:create",
            "cv:skill:update",
            "cv:skill:delete",
            "blog:message:query",
            "blog:message:review",
            "blog:message:moderate",
            "blog:message:create",
            "blog:message:deleteOwn",
            "blog:music:query",
            "blog:music:create",
            "blog:music:update",
            "blog:music:delete",
            "blog:rss:query",
            "blog:rss:update",
            "blog:rss:delete",
            "blog:rss:subscribe",
            "blog:rss:unsubscribe",
            "blog:visitor:query",
            "blog:visitor:block",
            "blog:visitor:unblock",
            "blog:visitor:delete",
            "blog:view:query",
            "blog:view:delete",
            "blog:statistics:query",
            "sys:log:query",
            "sys:log:delete");

    /**
     * 授权与菜单数据访问层
     */
    private final AuthorizationMapper authorizationMapper;

    /**
     * 带 Redis 缓存的用户能力加载服务
     */
    private final AuthorizationService authorizationService;

    /**
     * 为 Sa-Token 返回指定账号当前有效的权限码列表
     * 同一 HTTP 请求内复用请求级存储，避免多次权限注解校验重复查询。
     *
     * @param loginId 登录用户 ID
     * @param loginType Sa-Token 账号体系标识
     * @return 有效权限码列表
     */
    @Override
    public List<String> getPermissionList(Object loginId, String loginType) {
        return requestCapabilities(Long.parseLong(loginId.toString())).getPermissionCodes();
    }

    /**
     * 为 Sa-Token 返回指定账号当前有效的角色码列表
     * 复用单次请求级缓存与 Redis 授权缓存。
     *
     * @param loginId 登录用户 ID
     * @param loginType Sa-Token 账号体系标识
     * @return 有效角色码列表
     */
    @Override
    public List<String> getRoleList(Object loginId, String loginType) {
        return requestCapabilities(Long.parseLong(loginId.toString())).getRoleCodes();
    }

    /**
     * 查询指定用户的有效角色与权限能力视图
     * 通过独立 Spring Bean 调用以保证 {@code @Cacheable} 代理生效，避免同类自调用失效。
     *
     * @param userId 目标用户 ID
     * @return 用户授权能力视图
     */
    public CapabilitiesVO capabilities(long userId) {
        return authorizationService.loadCapabilities(userId);
    }

    /**
     * 直查数据库校验指定用户是否拥有目标权限并返回最高有效数据范围
     * 不经过缓存以保证写操作复核即时生效；返回 SELF 时，对应 Mapper SQL 仍需严格限定记录归属。
     *
     * @param userId 目标用户 ID
     * @param permission 业务权限码
     * @return 有效数据范围（优先返回 ALL，其次返回 SELF）
     */
    public String requireScope(long userId, String permission) {
        // 1. 遍历数据库实时授予记录，多角色并存时取最宽数据范围（ALL 优先于 SELF）
        String scope = null;
        for (AuthorizationMapper.Grant grant : authorizationMapper.grants(userId)) {
            if (!permission.equals(grant.getPermissionCode())) {
                continue;
            }
            if (AuthConstant.SCOPE_ALL.equals(grant.getDataScope())) {
                return AuthConstant.SCOPE_ALL;
            }
            scope = AuthConstant.SCOPE_SELF;
        }

        // 2. 未匹配到任何有效授权时抛出 403 拒绝访问
        if (scope == null) {
            throw new BusinessException(HttpStatus.FORBIDDEN.value(), ErrorCodeConstant.FORBIDDEN, MessageConstant.OPERATION_FORBIDDEN);
        }
        return scope;
    }

    /**
     * 查询并构建当前用户可访问的后台菜单树
     * 要求全部上级祖先菜单均有效且层级类型合法，自动过滤空目录、循环引用分支及无权限页面。
     *
     * @param userId 目标用户 ID
     * @return 排序且剪枝后的后台菜单树根节点列表
     */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public List<MenuNodeVO> menus(long userId) {
        // 1. 先检查是否具备后台入口权限，普通前台用户不返回任何后台菜单
        CapabilitiesVO capabilities = authorizationService.loadCapabilities(userId);
        if (!capabilities.getPermissionCodes().contains(AuthConstant.PERM_ADMIN_ACCESS)) {
            return List.of();
        }

        // 2. 筛选有效候选菜单：目录仅组织结构，页面与按钮须同时拥有对应有效权限码（隐藏项保留）
        Set<String> permissions = new HashSet<>(capabilities.getPermissionCodes());
        Map<Long, MenuGrant> candidates = new HashMap<>();
        for (MenuGrant menu : authorizationMapper.menus(userId)) {
            if (AuthConstant.MENU_DIRECTORY.equals(menu.getMenuType()) || permissions.contains(menu.getPermissionCode())) {
                candidates.put(menu.getMenuId(), menu);
            }
        }

        // 3. 逐项校验完整祖先链，剔除断链、循环或父子类型错配节点，并拆分为根节点与子节点映射
        Map<Long, List<MenuGrant>> children = new HashMap<>();
        List<MenuGrant> roots = new ArrayList<>();
        for (MenuGrant menu : candidates.values()) {
            if (validChain(menu, candidates)) {
                if (menu.getParentId() == null) {
                    roots.add(menu);
                } else {
                    children.computeIfAbsent(menu.getParentId(), key -> new ArrayList<>()).add(menu);
                }
            }
        }

        // 4. 逐层稳定排序并裁剪不含任何可访问页面的空目录
        return build(roots, children);
    }

    /**
     * 在单次请求范围内缓存并获取用户授权能力
     * 优先命中 SaHolder 请求存储，未命中或非 Web 请求上下文时回落至 Redis 授权缓存服务。
     *
     * @param userId 目标用户 ID
     * @return 用户授权能力视图
     */
    private CapabilitiesVO requestCapabilities(long userId) {
        // 1. 非 Web 请求上下文直接从授权服务读取
        if (!SaHolder.getContext().isValid()) {
            return authorizationService.loadCapabilities(userId);
        }

        // 2. 优先复用当前请求存储中的缓存结果
        String key = REQUEST_CAPABILITIES_PREFIX + userId;
        Object cached = SaHolder.getStorage().get(key);
        if (cached instanceof CapabilitiesVO capabilities) {
            return capabilities;
        }

        // 3. 首次加载后回写当前请求存储，供同请求后续权限校验复用
        CapabilitiesVO loaded = authorizationService.loadCapabilities(userId);
        SaHolder.getStorage().set(key, loaded);
        return loaded;
    }

    /**
     * 校验单个菜单节点向上追溯至根节点的完整祖先链是否合法
     * 检查项包括：无环检测、根节点不可为按钮、上级均已授权启用，以及父子类型约束（按钮归属页面，目录/页面归属目录）。
     *
     * @param menu 待校验的菜单授权记录
     * @param candidates 当前用户全部有效候选菜单映射
     * @return 祖先链完整且合法返回 true，否则返回 false
     */
    private boolean validChain(MenuGrant menu, Map<Long, MenuGrant> candidates) {
        // 1. 沿 parentId 向上追溯并记录已访问节点，检测并阻断环形引用
        Set<Long> seen = new HashSet<>();
        MenuGrant current = menu;
        while (current != null) {
            if (!seen.add(current.getMenuId())) {
                return false;
            }
            Long parentId = current.getParentId();

            // 2. 抵达根节点：允许目录或页面作为顶层节点，按钮必须挂在页面之下
            if (parentId == null) {
                return !AuthConstant.MENU_BUTTON.equals(current.getMenuType());
            }

            // 3. 校验父节点存在且父子类型匹配（按钮父级为页面，目录与页面父级为目录）
            MenuGrant parent = candidates.get(parentId);
            if (parent == null || !(AuthConstant.MENU_BUTTON.equals(current.getMenuType())
                    ? AuthConstant.MENU_PAGE.equals(parent.getMenuType()) : AuthConstant.MENU_DIRECTORY.equals(parent.getMenuType()))) {
                return false;
            }
            current = parent;
        }
        return false;
    }

    /**
     * 递归组装菜单树并剔除空目录
     * 同层按 sortOrder 升序、menuId 升序稳定排列，保留有效的隐藏页面与按钮节点交由前端处理。
     *
     * @param nodes 当前层待组装的菜单节点列表
     * @param children 父 ID 到子菜单列表的映射
     * @return 组装并剪枝后的菜单视图节点列表
     */
    private List<MenuNodeVO> build(List<MenuGrant> nodes, Map<Long, List<MenuGrant>> children) {
        List<MenuNodeVO> result = new ArrayList<>();

        // 1. 同级菜单按 sortOrder 优先、menuId 兜底稳定排序
        nodes.sort(Comparator.comparing(MenuGrant::getSortOrder).thenComparing(MenuGrant::getMenuId));
        for (MenuGrant node : nodes) {
            // 2. 先递归构建子树，若当前节点为目录且子树为空则裁剪丢弃
            List<MenuNodeVO> nested = build(new ArrayList<>(children.getOrDefault(node.getMenuId(), List.of())),
                    children);
            if (AuthConstant.MENU_DIRECTORY.equals(node.getMenuType()) && nested.isEmpty()) {
                continue;
            }

            // 3. 保留有效的页面、非空目录与按钮节点
            result.add(MenuNodeVO.from(node, nested));
        }
        return result;
    }
}
