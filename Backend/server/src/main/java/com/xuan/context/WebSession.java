package com.xuan.context;

import cn.dev33.satoken.stp.StpUtil;
import com.xuan.constant.ErrorCodeConstant;
import com.xuan.constant.HttpConstant;
import com.xuan.constant.MessageConstant;
import com.xuan.exception.BusinessException;
import com.xuan.properties.PublicSiteProperties;
import com.xuan.result.Result;
import com.xuan.utils.SessionUtils;
import com.xuan.utils.SessionUtils.LoginSession;
import com.xuan.vo.SessionVO;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;

import java.net.URI;
import java.util.Collections;
import java.util.List;

/**
 * 网页端会话上下文枚举 - 负责按站点路由隔离登录 Cookie 的读取、签发、清除与同源校验
 * 区分管理端（admin）与博客端（blog）两个独立站点会话，使用 {@code __Host-} 前缀安全 Cookie 防止子域覆盖，并在写操作及登出时校验同源与预期用户防串号。
 */
public enum WebSession {

    /**
     * 管理后台网页会话定义
     */
    ADMIN("admin", "__Host-dl-admin-session", SessionUtils.ADMIN_TIMEOUT_SECONDS),

    /**
     * 博客前台网页会话定义
     */
    BLOG("blog", "__Host-dl-blog-session", SessionUtils.BLOG_TIMEOUT_SECONDS);

    /**
     * 请求头名称：页面发起操作时声明的预期用户 ID，仅用于与服务端真实登录会话比对防串号
     */
    public static final String EXPECTED_USER = HttpConstant.HEADER_X_EXPECTED_USER_ID;

    /**
     * 请求属性键：保存服务端已校验通过的请求来源，供后续 OAuth 等授权流程复用
     */
    public static final String VERIFIED_ORIGIN = "com.xuan.context.WebSession.origin";

    /**
     * 对应的站点路由前缀及配置标识
     */
    private final String site;

    /**
     * 本端专属的登录会话 Cookie 名称
     */
    private final String cookieName;

    /**
     * 本端令牌与登录 Cookie 共用的有效期（单位：秒）
     */
    private final int timeoutSeconds;

    /**
     * 构造网页端会话枚举项
     *
     * @param site 站点标识（admin 或 blog）
     * @param cookieName 会话 Cookie 名称
     * @param timeoutSeconds 会话有效期（秒）
     */
    WebSession(String site, String cookieName, int timeoutSeconds) {
        this.site = site;
        this.cookieName = cookieName;
        this.timeoutSeconds = timeoutSeconds;
    }

    /**
     * 根据请求 Servlet 路径识别所属的网页端会话类型
     *
     * @param path 请求路径
     * @return 对应的网页端会话枚举；不属于管理端或博客端路径时返回 null
     */
    public static WebSession forPath(String path) {
        for (WebSession side : values()) {
            if (path.startsWith("/" + side.site + "/")) {
                return side;
            }
        }
        return null;
    }

    /**
     * 校验客户端声明的预期用户与服务端当前会话用户是否一致
     * 防止浏览器多标签页切换账号后误操作旧页面造成串号，真实身份始终以服务端会话为准。
     *
     * @param expectedUserId 请求头声明的预期用户 ID
     * @param currentUserId 服务端会话解析出的真实用户 ID
     */
    public static void requireExpectedUser(String expectedUserId, Object currentUserId) {
        if (!currentUserId.toString().equals(expectedUserId)) {
            throw new BusinessException(HttpStatus.CONFLICT.value(), "SESSION_ACCOUNT_CHANGED", MessageConstant.SESSION_ACCOUNT_CHANGED);
        }
    }

    /**
     * 校验写请求的同源来源并将已核验的来源写入请求属性
     * 优先严格匹配唯一 Origin 头；仅当浏览器未发送 Origin 头时，允许降级校验唯一且合法的 Referer 头。
     *
     * @param request 当前 HTTP 请求
     * @param sites 公开站点来源域名配置
     */
    public void verifyOrigin(HttpServletRequest request, PublicSiteProperties sites) {
        // 1. 优先要求存在且唯一的 Origin 头匹配本端受信任来源；缺失 Origin 时降级核验 Referer
        String origin = sites.origin(site);
        var origins = Collections.list(request.getHeaders(HttpHeaders.ORIGIN));
        if (!origins.equals(List.of(origin)) && (!origins.isEmpty() || !matchesReferer(request, origin))) {
            throw new BusinessException(403, ErrorCodeConstant.FORBIDDEN, MessageConstant.ORIGIN_NOT_ALLOWED);
        }

        // 2. 缓存校验通过的来源，供后续 OAuth 授权等环节直接读取
        request.setAttribute(VERIFIED_ORIGIN, origin);
    }

    /**
     * 校验唯一且合法的 Referer 请求头是否与受信任来源一致
     * 绝不从 Host 或反向代理转发头推断来源，避免被伪造绕过。
     *
     * @param request 当前 HTTP 请求
     * @param trustedOrigin 受信任的站点 Origin
     * @return Referer 唯一、格式合法且来源一致返回 true，否则返回 false
     */
    private static boolean matchesReferer(HttpServletRequest request, String trustedOrigin) {
        List<String> referers = Collections.list(request.getHeaders(HttpHeaders.REFERER));
        if (referers.size() != 1) {
            return false;
        }
        try {
            URI referer = URI.create(referers.getFirst());
            return referer.getScheme() != null && referer.getHost() != null && referer.getRawUserInfo() == null
                    && referer.getRawFragment() == null && trustedOrigin.equals(PublicSiteProperties.originOf(referer));
        } catch (IllegalArgumentException invalid) {
            return false;
        }
    }

    /**
     * 将本端登录 Cookie 中的会话令牌载入本次 Sa-Token 请求存储
     * 退出登录场景下，仅当令牌对应会话仍有效时校验预期用户头，避免已过期会话无法正常退出。
     *
     * @param request 当前 HTTP 请求
     * @param logout 是否为退出登录接口调用
     */
    public void load(HttpServletRequest request, boolean logout) {
        // 1. 读取本端有效格式的登录 Cookie，不存在则按匿名处理
        String token = readToken(request);
        if (token == null) {
            return;
        }

        // 2. 写入本次请求专属的 Sa-Token 存储，并在有效会话退出时校验防串号
        StpUtil.getStpLogic().setTokenValueToStorage(token);
        Object userId = logout ? StpUtil.getLoginIdByToken(token) : null;
        if (userId != null) {
            requireExpectedUser(request.getHeader(EXPECTED_USER), userId);
        }
    }

    /**
     * 获取读取本站来源配置时使用的站点标识
     *
     * @return 站点标识（admin 或 blog）
     */
    public String site() {
        return site;
    }

    /**
     * 获取本端令牌与登录 Cookie 共用的有效期（单位：秒）
     *
     * @return 有效期秒数
     */
    public int timeoutSeconds() {
        return timeoutSeconds;
    }

    /**
     * 判断请求是否携带了本站任一网页端登录 Cookie（包含已失效的 Cookie）
     * 主要用于移动端接口检测并拒绝 Bearer 令牌与网页 Cookie 混用。
     *
     * @param request 当前 HTTP 请求
     * @return 携带管理端或博客端登录 Cookie 返回 true，否则返回 false
     */
    public static boolean hasLoginCookie(HttpServletRequest request) {
        Cookie[] cookies = request.getCookies();
        if (cookies == null) {
            return false;
        }
        for (Cookie cookie : cookies) {
            if (ADMIN.cookieName.equals(cookie.getName()) || BLOG.cookieName.equals(cookie.getName())) {
                return true;
            }
        }
        return false;
    }

    /**
     * 从请求中提取本端唯一的合法登录令牌
     * 遇到同名重复 Cookie 或令牌格式/长度不符时直接放弃建立身份，防止 Cookie 注入混淆。
     *
     * @param request 当前 HTTP 请求
     * @return 提取到的本端会话令牌；未携带、重名或格式非法时返回 null
     */
    public String readToken(HttpServletRequest request) {
        // 1. 未携带任何 Cookie 时直接按匿名处理
        Cookie[] cookies = request.getCookies();
        if (cookies == null) {
            return null;
        }

        // 2. 仅提取本端 Cookie，发现重名或格式不合法立即返回 null
        String token = null;
        for (Cookie cookie : cookies) {
            if (cookieName.equals(cookie.getName())) {
                if (token != null || !SessionUtils.isWebToken(cookie.getValue(), timeoutSeconds)) {
                    return null;
                }
                token = cookie.getValue();
            }
        }
        return token;
    }

    /**
     * 构造网页端登录成功响应，通过 Set-Cookie 头下发本端会话令牌
     * 令牌仅通过 HttpOnly Cookie 传递，不暴露在响应体中。
     *
     * @param login 登录成功生成的会话结果
     * @return 携带 Set-Cookie 头与会话视图的响应实体
     */
    public ResponseEntity<Result<SessionVO>> login(LoginSession login) {
        return ResponseEntity.ok().header(HttpHeaders.SET_COOKIE, issue(login)).body(Result.ok(login.response()));
    }

    /**
     * 生成本端登录响应的 Set-Cookie 响应头字符串
     *
     * @param login 登录成功生成的会话结果
     * @return 格式化后的 Set-Cookie 头值
     */
    public String issue(LoginSession login) {
        return cookie(login.token(), timeoutSeconds);
    }

    /**
     * 构造清除本端登录 Cookie 的统一成功响应
     *
     * @return 携带过期 Set-Cookie 头的成功响应实体
     */
    public ResponseEntity<Result<Void>> clearLoginCookie() {
        return ResponseEntity.ok().header(HttpHeaders.SET_COOKIE, cookie("", 0)).body(Result.ok(null));
    }

    /**
     * 生成符合安全规范的 Set-Cookie 头字符串
     * 签发与清除保持完全一致的 Secure、HttpOnly、SameSite=Strict 与 Path=/ 属性，确保浏览器正确覆盖。
     *
     * @param value Cookie 值（清除时传空串）
     * @param maxAge 有效秒数（清除时传 0）
     * @return Set-Cookie 头字符串
     */
    private String cookie(String value, int maxAge) {
        return ResponseCookie.from(cookieName, value).secure(true).httpOnly(true)
                .sameSite("Strict").path("/").maxAge(maxAge).build().toString();
    }
}
