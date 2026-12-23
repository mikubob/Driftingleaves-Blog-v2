package com.xuan.constant;

/**
 * HTTP常量类 - 定义系统通用的 HTTP 请求头、响应头、状态码与上传体大小上限
 * 供过滤器、拦截器、异常处理及文件上传模块统一使用。
 */
public final class HttpConstant {

    /**
     * 代理透传的客户端原始 IP 请求头名称
     */
    public static final String HEADER_X_FORWARDED_FOR = "X-Forwarded-For";

    /**
     * 客户端声明当前期望操作的用户 ID 请求头名称（用于防止多标签页切换账号串号）
     */
    public static final String HEADER_X_EXPECTED_USER_ID = "X-Expected-User-Id";

    /**
     * 限流或临时受限时提示客户端等待重试秒数的响应头名称
     */
    public static final String HEADER_RETRY_AFTER = "Retry-After";

    /**
     * 缓存控制响应头名称
     */
    public static final String HEADER_CACHE_CONTROL = "Cache-Control";

    /**
     * 来源地址策略响应头名称
     */
    public static final String HEADER_REFERRER_POLICY = "Referrer-Policy";

    /**
     * 内容类型嗅探防护响应头名称
     */
    public static final String HEADER_CONTENT_TYPE_OPTIONS = "X-Content-Type-Options";

    /**
     * 内容展示与下载处置方式响应头名称
     */
    public static final String HEADER_CONTENT_DISPOSITION = "Content-Disposition";

    /**
     * HTTP 状态码：请求过于频繁（429 Too Many Requests）
     */
    public static final int STATUS_TOO_MANY_REQUESTS = 429;

    /**
     * 缓存控制头值：禁止缓存任何响应内容
     */
    public static final String CACHE_NO_STORE = "no-store";

    /**
     * 来源地址策略头值：跳转时不携带 Referer 信息
     */
    public static final String REFERRER_NO_REFERRER = "no-referrer";

    /**
     * 内容类型嗅探防护头值：禁止浏览器猜测响应 MIME 类型
     */
    public static final String NOSNIFF = "nosniff";

    /**
     * 响应内容类型：UTF-8 编码的 JSON 数据
     */
    public static final String APPLICATION_JSON_UTF8 = "application/json;charset=UTF-8";

    /**
     * 单个文件上传请求体上限（单位：字节，129 MiB，音频上限 128 MiB 另留 1 MiB 表单开销）
     */
    public static final long MAX_UPLOAD_REQUEST_BYTES = 129L * 1024 * 1024;

    private HttpConstant() {
    }
}
