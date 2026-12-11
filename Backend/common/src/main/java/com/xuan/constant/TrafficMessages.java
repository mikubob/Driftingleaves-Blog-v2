package com.xuan.constant;

/** 提供访问保护、在线连接和访问统计提示。 */
public final class TrafficMessages {

    public static final String IP_LOOKUP_INTERRUPTED = "IP地域查询被中断";
    public static final String IP_LOOKUP_UNAVAILABLE = "IP地域查询暂不可用";
    public static final String ANALYTICS_ORIGIN_FORBIDDEN = "请从本站页面提交访问记录。";
    public static final String ANALYTICS_SITE_ORIGIN_MISMATCH = "访问记录的站点与当前页面不符，请刷新页面。";
    public static final String IP_UNAVAILABLE = "无法确认访问地址";
    public static final String REQUEST_PROTECTION_UNAVAILABLE = "暂时无法处理请求，请稍后重试。";
    public static final String ACCESS_TEMPORARILY_BLOCKED = "访问暂时受限";
    public static final String RATE_LIMITED = "请求过于频繁";
    public static final String ONLINE_TICKET_INVALID = "连接凭证已失效或无效，请重新连接。";
    public static final String INVALID_TRACKING_PATH = "访问路径或来源地址不符合要求";
    public static final String IP_BLOCKED = "当前 IP 已被封禁";
    public static final String VISITOR_CONFLICT = "访客记录已存在，请刷新页面后重试。";
    public static final String INVALID_WEBSOCKET_HANDSHAKE = "未能建立在线连接，请刷新页面后重试。";
    public static final String ONLINE_ORIGIN_FORBIDDEN = "请从本站页面建立在线连接。";
    public static final String ONLINE_UNAVAILABLE = "在线连接暂不可用";
    public static final String SITE_MISMATCH = "所选站点与当前页面不符，请重新选择。";
    public static final String VISITOR_TRACKING_BLOCKED = "当前访问记录暂时无法保存。";
    public static final String ARTICLE_PATH_MISMATCH = "所选文章与访问页面不符，请重新选择。";
    public static final String NOT_FOUND_REPORT_ORIGIN_FORBIDDEN = "请从本站页面提交缺失页面报告。";
    public static final String NOT_FOUND_REPORT_INPUT_NOT_ALLOWED = "报告缺失页面时无需填写额外信息，请刷新页面后重试。";
    public static final String ONLINE_PATH_WITH_QUERY_OR_FRAGMENT = "在线连接只需要页面路径，请移除问号或井号及其后的内容。";
    public static final String INVALID_PAGE_VIEW_PATH = "请输入不带查询参数的页面路径。";
    public static final String PAGE_VIEW_NOT_FOUND = "浏览记录不存在";
    public static final String INVALID_STATISTICS_DATE_RANGE = "请同时选择开始和结束日期，范围不得超过 10 年。";
    public static final String VISITOR_NOT_FOUND = "访客统计不存在";
    public static final String UNBLOCK_IP_BEFORE_DELETE = "请先解除该记录的 IP 封禁再删除";
    public static final String VISITOR_IP_MISSING = "该访客没有可封禁的 IP 地址";
    public static final String INVALID_BLOCK_END = "封禁结束时间必须晚于现在，请重新选择。";
    public static final String ONLINE_RATE_LIMITED = "消息过于频繁";
    public static final String HEARTBEAT_CLOSE_REASON = "心跳超时";
    public static final String HEARTBEAT_EXPIRED = "心跳已超时";
    public static final String ONLINE_PROTOCOL_INVALID = "在线连接收到无法识别的消息，请刷新页面后重试。";

    private TrafficMessages() {
    }
}
