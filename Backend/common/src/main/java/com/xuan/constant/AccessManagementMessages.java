package com.xuan.constant;

/** 提供角色、权限、菜单和操作日志提示。 */
public final class AccessManagementMessages {

    public static final String ADMIN_ENDPOINT_PERMISSION_UNDECLARED = "当前后台操作无法使用，请联系站点管理员。";
    public static final String ROLE_CODE_CONFLICT = "角色编码已存在，不允许重复，请修改后重试。";
    public static final String PERMISSION_CODE_CONFLICT = "权限编码已存在，不允许重复，请修改后重试。";
    public static final String MENU_CODE_CONFLICT = "菜单编码已存在，不允许重复，请修改后重试。";
    public static final String ROUTE_NAME_CONFLICT = "路由名称已存在，不允许重复，请修改后重试。";
    public static final String ROUTE_PATH_CONFLICT = "路由路径已存在，不允许重复，请修改后重试。";
    public static final String MENU_CHECKPOINT_MISSING = "暂时无法保存菜单设置，请联系站点管理员。";
    public static final String BUTTON_ROUTE_NOT_ALLOWED = "按钮不能配置路由名称、路由路径或页面组件，请清空这些设置。";
    public static final String BUTTON_NAVIGATION_NOT_ALLOWED = "按钮不能显示在导航菜单中，请关闭显示设置。";
    public static final String MENU_ROUTE_REQUIRED = "目录和页面必须填写路由名称及路由路径。";
    public static final String INVALID_PAGE_COMPONENT = "页面组件无效，请从组件列表重新选择。";
    public static final String PAGE_ONLY_CACHING = "只有页面支持缓存，目录和按钮请关闭缓存设置。";
    public static final String INVALID_MENU_ICON = "菜单图标无效，请从图标列表重新选择。";
    public static final String DIRECTORY_PERMISSION_NOT_ALLOWED = "目录不需要绑定权限，请清空权限设置。";
    public static final String MENU_PERMISSION_REQUIRED = "页面和按钮必须绑定有效权限，请重新选择权限。";
    public static final String INVALID_INTERNAL_ROUTE_PATH = "路由路径格式无效，请填写以 / 开头的站内路径，例如 /articles。";
    public static final String INVALID_MENU_ROUTE_PATH = "路由路径须以 / 开头，只能使用英文字符，不能包含空格、查询参数、锚点或上级目录。";
    public static final String MENU_CYCLE = "不能将菜单移到它自己或下级菜单下。";
    public static final String BUTTON_REQUIRES_PAGE = "按钮必须属于页面";
    public static final String INVALID_MENU_PARENT = "所选上级菜单不存在或不适用于此菜单，请重新选择。";
    public static final String MENU_NOT_FOUND = "菜单不存在";
    public static final String MENU_REVISION_CONFLICT = "菜单已有更新，请刷新详情后再操作。";
    public static final String MENU_HAS_CHILDREN = "请先移走或删除下级菜单。";
    public static final String AUDIT_LOG_NOT_FOUND = "日志不存在";
    public static final String ADMIN_ROLE_NOT_INITIALIZED = "管理员角色设置有误，请联系站点管理员。";
    public static final String PERMISSION_NOT_FOUND = "权限不存在";
    public static final String PERMISSION_REVISION_CONFLICT = "权限已有更新，请刷新详情后再操作。";
    public static final String BUILT_IN_PERMISSION_CANNOT_DELETE = "系统自带的权限不能删除。";
    public static final String PERMISSION_IN_USE = "该权限仍被菜单使用，请先解除绑定。";
    public static final String LAST_ADMIN_REQUIRED = "请至少保留一个能够登录后台的管理员账号。";
    public static final String INVALID_PERMISSION_IDS = "所选权限不存在或已停用，请重新选择。";
    public static final String INVALID_MENU_PERMISSIONS = "请确认所选菜单及其各级上级菜单都已启用，并选中相关页面和按钮所需的权限。";
    public static final String INVALID_MENU_ANCESTOR = "所选菜单的上级结构不符合要求，请调整菜单后重试。";
    public static final String ROLE_NOT_FOUND = "角色不存在";
    public static final String ROLE_REVISION_CONFLICT = "角色已有更新，请刷新详情后再操作。";
    public static final String BUILT_IN_ROLE_CANNOT_DELETE = "内置角色禁止删除";

    private AccessManagementMessages() {
    }
}
