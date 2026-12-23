package com.xuan.constant;

/**
 * 错误码常量类 - 定义统一接口响应与业务异常使用的标准错误码
 * 包含通用请求与系统级错误码、认证授权错误码及特定业务冲突错误码，避免在业务层和异常处理器中散落魔法字符串。
 */
public final class ErrorCodeConstant {

    /**
     * 请求处理成功
     */
    public static final String OK = "OK";

    /**
     * 请求参数校验失败
     */
    public static final String VALIDATION_ERROR = "VALIDATION_ERROR";

    /**
     * 未登录或身份凭证无效
     */
    public static final String UNAUTHENTICATED = "UNAUTHENTICATED";

    /**
     * 已认证但缺少对应操作权限
     */
    public static final String FORBIDDEN = "FORBIDDEN";

    /**
     * 访问被风控或封禁策略拦截
     */
    public static final String ACCESS_BLOCKED = "ACCESS_BLOCKED";

    /**
     * 请求的资源或接口不存在
     */
    public static final String NOT_FOUND = "NOT_FOUND";

    /**
     * 请求的 HTTP 方法不被支持
     */
    public static final String METHOD_NOT_ALLOWED = "METHOD_NOT_ALLOWED";

    /**
     * 唯一约束冲突（如用户名、邮箱、标识重复）
     */
    public static final String UNIQUE_CONFLICT = "UNIQUE_CONFLICT";

    /**
     * 资源当前业务状态不允许执行该操作
     */
    public static final String STATE_CONFLICT = "STATE_CONFLICT";

    /**
     * 请求体或上传文件体积超过允许上限
     */
    public static final String PAYLOAD_TOO_LARGE = "PAYLOAD_TOO_LARGE";

    /**
     * 请求内容的媒体类型不被支持
     */
    public static final String UNSUPPORTED_MEDIA_TYPE = "UNSUPPORTED_MEDIA_TYPE";

    /**
     * 请求频率触发限流阈值
     */
    public static final String RATE_LIMITED = "RATE_LIMITED";

    /**
     * 服务器内部发生未预期异常
     */
    public static final String INTERNAL_ERROR = "INTERNAL_ERROR";

    /**
     * 依赖服务或系统当前暂不可用
     */
    public static final String SERVICE_UNAVAILABLE = "SERVICE_UNAVAILABLE";

    /**
     * 目标账号已被禁用
     */
    public static final String ACCOUNT_DISABLED = "ACCOUNT_DISABLED";

    /**
     * 不能移除或停用最后一个可登录后台的管理员账号
     */
    public static final String LAST_ADMIN = "LAST_ADMIN";

    /**
     * 目标资源正被其他业务引用，无法删除
     */
    public static final String RESOURCE_IN_USE = "RESOURCE_IN_USE";

    /**
     * 敏感操作需要用户近期重新完成身份认证
     */
    public static final String REAUTH_REQUIRED = "REAUTH_REQUIRED";

    /**
     * 邮箱验证码错误、已过期或已使用
     */
    public static final String EMAIL_CODE_INVALID = "EMAIL_CODE_INVALID";

    /**
     * 身份认证失败（如凭据校验未通过或第三方授权失败）
     */
    public static final String AUTH_FAILED = "AUTH_FAILED";

    private ErrorCodeConstant() {
    }
}
