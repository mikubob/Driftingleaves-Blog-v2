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

/** 按接口所属端读取和签发登录 Cookie。 */
public enum WebSession {

    ADMIN("admin", "__Host-dl-admin-session", SessionUtils.ADMIN_TIMEOUT_SECONDS),
    BLOG("blog", "__Host-dl-blog-session", SessionUtils.BLOG_TIMEOUT_SECONDS);

    /** 页面发起操作时使用的账号，仅供与当前会话比对。 */
    public static final String EXPECTED_USER = HttpConstant.HEADER_X_EXPECTED_USER_ID;
    /** 保存服务端已核对的请求来源，供后续授权流程使用。 */
    public static final String VERIFIED_ORIGIN = "com.xuan.context.WebSession.origin";

    private final String site;
    private final String cookieName;
    private final int timeoutSeconds;

    WebSession(String site, String cookieName, int timeoutSeconds) {
        this.site = site;
        this.cookieName = cookieName;
        this.timeoutSeconds = timeoutSeconds;
    }

    /** 根据接口路径确定网页端，其他端返回 null。 */
    public static WebSession forPath(String path) {
        for (WebSession side : values()) {
            if (path.startsWith("/" + side.site + "/")) {
                return side;
            }
        }
        return null;
    }

    /** 核对页面账号，身份仍由当前登录会话决定。 */
    public static void requireExpectedUser(String expectedUserId, Object currentUserId) {
        if (!currentUserId.toString().equals(expectedUserId)) {
            throw new BusinessException(HttpStatus.CONFLICT.value(), "SESSION_ACCOUNT_CHANGED", MessageConstant.SESSION_ACCOUNT_CHANGED);
        }
    }

    /** 写入时核对本站来源。仅当缺少 Origin 时才允许从唯一的 Referer 取来源。 */
    public void verifyOrigin(HttpServletRequest request, PublicSiteProperties sites) {
        String origin = sites.origin(site);
        var origins = Collections.list(request.getHeaders(HttpHeaders.ORIGIN));
        if (!origins.equals(List.of(origin)) && (!origins.isEmpty() || !matchesReferer(request, origin))) {
            throw new BusinessException(403, ErrorCodeConstant.FORBIDDEN, MessageConstant.ORIGIN_NOT_ALLOWED);
        }
        request.setAttribute(VERIFIED_ORIGIN, origin);
    }

    /** 仅接受唯一且可解析的 Referer，不从 Host 或转发头推断来源。 */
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

    /** 加载本端 Cookie。退出时仅对仍有效的会话核对页面账号。 */
    public void load(HttpServletRequest request, boolean logout) {
        String token = readToken(request);
        if (token == null) {
            return;
        }
        StpUtil.getStpLogic().setTokenValueToStorage(token);
        Object userId = logout ? StpUtil.getLoginIdByToken(token) : null;
        if (userId != null) {
            requireExpectedUser(request.getHeader(EXPECTED_USER), userId);
        }
    }

    /** 返回读取本站来源配置时使用的站点标识。 */
    public String site() {
        return site;
    }

    /** 返回本端令牌与登录 Cookie 共用的有效期（秒）。 */
    public int timeoutSeconds() {
        return timeoutSeconds;
    }

    /** 判断请求是否携带本站任一网页登录 Cookie，包括值已失效的 Cookie。 */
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

    /** 只读取本端登录 Cookie，遇到重名或格式不符的值时不建立登录身份。 */
    public String readToken(HttpServletRequest request) {
        // 没有登录凭据时按匿名请求处理
        Cookie[] cookies = request.getCookies();
        if (cookies == null) {
            return null;
        }
        // 只读取当前站点的登录凭据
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

    /** 返回登录结果，令牌只通过本端 Cookie 传递。 */
    public ResponseEntity<Result<SessionVO>> login(LoginSession login) {
        return ResponseEntity.ok().header(HttpHeaders.SET_COOKIE, issue(login)).body(Result.ok(login.response()));
    }

    /** 生成本端登录响应的 Set-Cookie 头。 */
    public String issue(LoginSession login) {
        return cookie(login.token(), timeoutSeconds);
    }

    /** 清除当前端登录 Cookie 并返回统一成功响应。 */
    public ResponseEntity<Result<Void>> clearLoginCookie() {
        return ResponseEntity.ok().header(HttpHeaders.SET_COOKIE, cookie("", 0)).body(Result.ok(null));
    }

    /** 签发和清除时使用相同的路径与安全属性。 */
    private String cookie(String value, int maxAge) {
        return ResponseCookie.from(cookieName, value).secure(true).httpOnly(true)
                .sameSite("Strict").path("/").maxAge(maxAge).build().toString();
    }
}
