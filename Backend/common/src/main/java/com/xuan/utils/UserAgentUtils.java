package com.xuan.utils;

/**
 * 客户端设备识别工具类 - 从 HTTP User-Agent 请求头解析常见浏览器与操作系统名称
 * 仅提取标准化的浏览器和系统展示名供访问统计与会话管理展示，不对外暴露原始 User-Agent 文本。
 */
public final class UserAgentUtils {

    private UserAgentUtils() {
    }

    /**
     * 从 User-Agent 中识别客户端浏览器名称
     * 按特征特异性从高到低匹配：优先识别内嵌与 Chromium 衍生浏览器，再匹配 Chrome、Firefox、Safari 与旧版 IE。
     *
     * @param agent HTTP 请求头中的原始 User-Agent 字符串
     * @return 识别出的标准浏览器名称；入参为空白或无法识别时返回 null
     */
    public static String browser(String agent) {
        if (agent == null || agent.isBlank()) {
            return null;
        }
        // 1. 优先识别同时携带 Chrome/Safari 兼容标记的衍生或内嵌浏览器
        if (agent.contains("MicroMessenger/")) {
            return "微信";
        }
        if (agent.contains("Edg/") || agent.contains("EdgA/") || agent.contains("EdgiOS/")) {
            return "Edge";
        }
        if (agent.contains("OPR/") || agent.contains("Opera/")) {
            return "Opera";
        }
        if (agent.contains("SamsungBrowser/")) {
            return "Samsung Internet";
        }
        if (agent.contains("QQBrowser/") || agent.contains("MQQBrowser/")) {
            return "QQ浏览器";
        }
        // 2. 再匹配主流通用浏览器及历史 IE 标识
        if (agent.contains("Chrome/") || agent.contains("CriOS/")) {
            return "Chrome";
        }
        if (agent.contains("Firefox/") || agent.contains("FxiOS/")) {
            return "Firefox";
        }
        if (agent.contains("Safari/")) {
            return "Safari";
        }
        if (agent.contains("Trident/") || agent.contains("MSIE ")) {
            return "Internet Explorer";
        }
        return null;
    }

    /**
     * 从 User-Agent 中识别客户端操作系统名称
     * 优先匹配具体终端与移动系统标识，避免 Android（含 Linux）或 iOS（含 Mac OS X）被桌面系统误判。
     *
     * @param agent HTTP 请求头中的原始 User-Agent 字符串
     * @return 识别出的标准操作系统名称；入参为空白或无法识别时返回 null
     */
    public static String operatingSystem(String agent) {
        if (agent == null || agent.isBlank()) {
            return null;
        }
        // 1. 优先识别 Windows、移动端与 Chrome OS，避免兼容标记导致误判
        if (agent.contains("Windows NT")) {
            return "Windows";
        }
        if (agent.contains("Android")) {
            return "Android";
        }
        if (agent.contains("iPhone") || agent.contains("iPad") || agent.contains("iPod")) {
            return "iOS";
        }
        if (agent.contains("CrOS")) {
            return "Chrome OS";
        }
        // 2. 最后匹配通用桌面系统标识
        if (agent.contains("Macintosh") || agent.contains("Mac OS X")) {
            return "macOS";
        }
        if (agent.contains("Linux")) {
            return "Linux";
        }
        return null;
    }
}
