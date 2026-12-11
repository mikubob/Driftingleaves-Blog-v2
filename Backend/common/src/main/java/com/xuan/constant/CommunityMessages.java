package com.xuan.constant;

/** 提供评论、留言、友链和订阅提示。 */
public final class CommunityMessages {

    public static final String SUBSCRIPTION_TICKET_INVALID = "订阅链接无效或已过期，请重新申请。";
    public static final String USER_SUBSCRIPTION_CONFLICT = "当前账号已有订阅，请刷新页面后修改已有订阅。";
    public static final String SUBSCRIPTION_EMAIL_CONFLICT = "订阅邮箱已被使用，请更换邮箱。";
    public static final String ARTICLE_COMMENT_CONFLICT = "这条文章评论已存在，请刷新评论列表后重试。";
    public static final String COMMENTS_CLOSED = "评论已关闭";
    public static final String PARENT_COMMENT_NOT_REPLYABLE = "这条评论已无法回复，请刷新评论列表。";
    public static final String COMMENT_CONFIG_UNAVAILABLE = "评论配置不可用";
    public static final String COMMENT_RELATIONSHIP_INVALID = "该文章的评论关联异常，暂时无法删除文章，请联系站点管理员。";
    public static final String COMMENT_REVISION_CONFLICT = "评论已有更新，请刷新详情后再操作。";
    public static final String COMMENT_NOT_FOUND = "评论不存在";
    public static final String DELETE_EXISTING_LINK_APPLICATION = "请先删除已有的友链申请";
    public static final String LINK_APPLICATION_LIMIT = "今天的友链申请次数已用完";
    public static final String LINK_NOT_FOUND = "友链不存在";
    public static final String INVALID_LINK_URL = "友链地址无效，请填写以 http:// 或 https:// 开头的外部地址。";
    public static final String INVALID_LINK_AVATAR_URL = "友链头像地址无效，请填写以 http:// 或 https:// 开头的外部图片地址。";
    public static final String LINK_APPLICANT_UNAVAILABLE = "所选用户不存在或已禁用。";
    public static final String LINK_APPLICATION_EXISTS = "所选用户已有友链申请。";
    public static final String LINK_REVISION_CONFLICT = "友链已有更新，请刷新详情后再操作。";
    public static final String MESSAGE_CONFIG_UNAVAILABLE = "留言配置不可用";
    public static final String MESSAGES_CLOSED = "留言已关闭";
    public static final String VIEW_ALL_MESSAGES_FORBIDDEN = "没有查询全部留言的权限";
    public static final String MESSAGE_NOT_FOUND = "留言不存在";
    public static final String INVALID_MESSAGE_STATE = "留言状态不允许此操作";
    public static final String REVIEW_COMMENT_QUERY_FORBIDDEN = "没有评论查询权限";
    public static final String REVIEW_MESSAGE_QUERY_FORBIDDEN = "没有留言查询权限";
    public static final String ACCOUNT_EMAIL_REQUIRED = "请先在个人资料中设置账号邮箱";
    public static final String SUBSCRIPTION_EMAIL_MISMATCH = "订阅邮箱必须与当前登录账号邮箱一致";
    public static final String SUBSCRIBER_UNAVAILABLE = "当前邮箱尚未验证或用户已停用";
    public static final String SUBSCRIPTION_NOT_FOUND = "订阅不存在";

    private CommunityMessages() {
    }
}
