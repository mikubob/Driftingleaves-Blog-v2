package com.xuan.constant;

/**
 * 状态常量类 - 定义账号启用、内容审核、邮件订阅、访客封禁、友链申请与操作日志状态码
 * 供各业务实体状态流转与条件筛选统一引用。
 */
public final class StatusConstant {

    /**
     * 通用状态：停用或禁用
     */
    public static final int DISABLED = 0;

    /**
     * 通用状态：启用或正常
     */
    public static final int ENABLED = 1;

    /**
     * 内容审核状态：等待审核
     */
    public static final int REVIEW_PENDING = 0;

    /**
     * 内容审核状态：审核通过
     */
    public static final int REVIEW_APPROVED = 1;

    /**
     * 邮件订阅状态：待邮箱验证
     */
    public static final int SUBSCRIPTION_PENDING = 0;

    /**
     * 邮件订阅状态：已验证并生效
     */
    public static final int SUBSCRIPTION_ACTIVE = 1;

    /**
     * 邮件订阅状态：已退订
     */
    public static final int SUBSCRIPTION_UNSUBSCRIBED = 2;

    /**
     * 访客封禁状态：正常访问
     */
    public static final int VISITOR_NORMAL = 0;

    /**
     * 访客封禁状态：已被封禁
     */
    public static final int VISITOR_BLOCKED = 1;

    /**
     * 友链申请状态：待管理员审核
     */
    public static final int FRIEND_LINK_PENDING = 0;

    /**
     * 审计操作日志结果：执行失败
     */
    public static final int LOG_FAILURE = 0;

    /**
     * 审计操作日志结果：执行成功
     */
    public static final int LOG_SUCCESS = 1;

    private StatusConstant() {
    }
}
