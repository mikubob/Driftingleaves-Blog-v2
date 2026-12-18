package com.xuan.constant;

/** 账号启用、内容审核、订阅、访客封禁和操作日志状态。 */
public final class StatusConstant {

    /** 停用。 */
    public static final int DISABLED = 0;
    /** 启用。 */
    public static final int ENABLED = 1;

    /** 等待审核。 */
    public static final int REVIEW_PENDING = 0;
    /** 审核通过。 */
    public static final int REVIEW_APPROVED = 1;

    /** 订阅待验证。 */
    public static final int SUBSCRIPTION_PENDING = 0;
    /** 订阅已生效。 */
    public static final int SUBSCRIPTION_ACTIVE = 1;
    /** 已退订。 */
    public static final int SUBSCRIPTION_UNSUBSCRIBED = 2;

    /** 访客正常。 */
    public static final int VISITOR_NORMAL = 0;
    /** 访客已封禁。 */
    public static final int VISITOR_BLOCKED = 1;

    /** 友链申请待审核。 */
    public static final int FRIEND_LINK_PENDING = 0;

    /** 操作失败。 */
    public static final int LOG_FAILURE = 0;
    /** 操作成功。 */
    public static final int LOG_SUCCESS = 1;

    private StatusConstant() {
    }
}
