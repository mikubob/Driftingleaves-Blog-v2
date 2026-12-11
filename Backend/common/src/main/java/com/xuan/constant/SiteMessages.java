package com.xuan.constant;

/** 提供站点配置和展示资料提示。 */
public final class SiteMessages {

    public static final String INVALID_PUBLIC_BASE_URL = "站点访问地址有误，请联系站点管理员。";
    public static final String OVERLAPPING_SITE_ROUTES = "站点访问地址有冲突，请联系站点管理员。";
    public static final String MAIL_UNAVAILABLE = "邮件服务暂不可用";
    public static final String INVALID_EXPERIENCE_MEDIA_URL = "请填写以 http:// 或 https:// 开头的外部媒体地址。";
    public static final String PROFILE_NOT_FOUND = "资料不存在";
    public static final String PUBLIC_SITE_CONFIG_UNAVAILABLE = "公开站点配置不可用";
    public static final String SITEMAP_PAGE_NOT_FOUND = "站点地图页不存在";
    public static final String CONFIG_NOT_FOUND = "配置不存在";
    public static final String CONFIG_TOO_LARGE = "配置内容不能超过 16 KiB，请缩短后重试。";
    public static final String SITE_TITLE = "站点标题";
    public static final String SITE_DESCRIPTION = "站点描述";
    public static final String ICP_RECORD = "ICP备案号";
    public static final String PUBLIC_SECURITY_RECORD = "公安备案号";
    public static final String SITE_START_DATE = "建站日期";
    public static final String INVALID_START_DATE_FORMAT = "建站日期无效，请选择有效日期，格式为年-月-日。";
    public static final String INVALID_START_DATE = "建站日期无效，请选择真实存在的日期。";
    public static final String PRIVATE_DISCUSSION_CONFIG = "评论和留言配置不能公开，请关闭公开设置。";
    public static final String INVALID_DISCUSSION_SWITCH = "启用和审核设置必须为开启或关闭，请重新选择。";
    public static final String SITE_CONFIG_UNAVAILABLE = "站点配置不可用";
    public static final String CONFIG_REVISION_CONFLICT = "配置已有更新，请刷新详情后再操作。";
    public static final String INVALID_CONFIG_ITEMS = "配置项目不完整或包含不支持的设置，请刷新设置页面后重新填写。";
    public static final String INVALID_OWNER_DISPLAY_URL = "请填写以 http:// 或 https:// 开头的外部链接。";
    public static final String PROTECTION_ROLE_NOT_INITIALIZED = "管理员角色设置有误，请联系站点管理员。";
    public static final String INVALID_PROFILE_ICON = "请从可用图标中选择，或填写有效的外部图标链接。";
    public static final String INVALID_SOCIAL_URL = "社交地址无效，请填写有效的网站链接、邮件地址或电话号码。";
    public static final String PUBLIC_CACHE_UNAVAILABLE = "暂时无法保存修改，请稍后重试。";
    public static final String REQUIRED_TEXT = "请填写%s。";
    public static final String TEXT_LENGTH_RANGE = "%s应为 %s 至 %s 个字符。";

    private SiteMessages() {
    }
}
