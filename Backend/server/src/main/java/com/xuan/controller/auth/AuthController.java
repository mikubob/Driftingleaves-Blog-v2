package com.xuan.controller.auth;

import com.xuan.annotation.RateLimit;
import com.xuan.constant.ErrorCodeConstant;
import com.xuan.constant.HttpConstant;
import com.xuan.constant.MessageConstant;
import com.xuan.constant.RateLimitConstant;
import com.xuan.context.WebSession;
import com.xuan.dto.EmailAddressDTO;
import com.xuan.dto.EmailCodeDTO;
import com.xuan.dto.EmailLoginDTO;
import com.xuan.dto.LoginDTO;
import com.xuan.dto.OAuthAuthorizeDTO;
import com.xuan.dto.OAuthExchangeDTO;
import com.xuan.dto.RegisterDTO;
import com.xuan.exception.BusinessException;
import com.xuan.result.Result;
import com.xuan.service.IAuthService;
import com.xuan.service.IAuthService.OAuthAuthorizeSession;
import com.xuan.utils.SessionUtils.LoginSession;
import com.xuan.vo.MeVO;
import com.xuan.vo.MobileSessionVO;
import com.xuan.vo.OAuthAuthorizeVO;
import com.xuan.vo.OAuthLoginResultVO;
import com.xuan.vo.ProviderVO;
import com.xuan.vo.SessionVO;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.time.Duration;
import java.util.List;

/**
 * 认证与授权前端控制器 - 提供用户注册、登录注销与第三方 OAuth 授权相关的 REST API 接口
 * 面向博客前台、管理后台与手机后台，提供账号密码登录、邮箱验证码登录、登出以及第三方平台授权回调与票据兑换能力
 */
@Slf4j
@RestController
@RequiredArgsConstructor
public class AuthController {

    /**
     * 第三方授权浏览器标识 Cookie，不作为登录凭据。
     */
    private static final String BROWSER_COOKIE = "__Host-dl-oauth-browser";

    private final IAuthService authService;

    /**
     * 用户注册
     * 此接口用于博客端新用户注册账号，校验注册信息后创建用户并返回当前用户资料
     *
     * @param body 注册参数对象，包含用户名、邮箱、验证码与密码等注册信息
     * @param request 当前 HTTP 请求对象，用于提取客户端环境与风控信息
     * @param browser OAuth 浏览器标识 Cookie 值，可为空，用于关联第三方授权流程
     * @return HTTP 201 响应，包含注册成功后的当前用户资料 {@link MeVO}
     */
    @PostMapping("/blog/auth/register")
    public ResponseEntity<Result<MeVO>> register(@Valid @RequestBody RegisterDTO body,
            HttpServletRequest request,
            @CookieValue(value = BROWSER_COOKIE, required = false) String browser) {
        log.info("用户注册");
        // 1. 执行用户注册并获取新建用户资料
        MeVO me = authService.register(body, request, browser);
        // 2. 返回 201 创建响应
        return ResponseEntity.status(201).body(Result.ok(me));
    }

    /**
     * 用户名密码登录
     * 此接口用于管理后台和博客前台使用账号密码登录，校验通过后签发对应端的登录 Cookie 与会话信息
     *
     * @param body 登录参数对象，包含账号、密码及图形验证码等信息
     * @param request 当前 HTTP 请求对象，用于识别请求所属端及客户端信息
     * @return 包含登录 Cookie 响应头与会话资料 {@link SessionVO} 的响应结果
     */
    @PostMapping({"/admin/auth/login", "/blog/auth/login"})
    @RateLimit(value = RateLimitConstant.LOGIN_TOTAL, limit = RateLimitConstant.LOGIN_TOTAL_LIMIT)
    public ResponseEntity<Result<SessionVO>> login(@Valid @RequestBody LoginDTO body,
            HttpServletRequest request) {
        log.info("用户名密码登录");
        // 1. 根据请求路径解析所属端（管理后台或博客前台）
        WebSession side = WebSession.forPath(request.getServletPath());
        // 2. 校验凭证并创建登录会话
        LoginSession session = authService.login(body, side, request);
        // 3. 写入对应端的登录 Cookie 并返回会话信息
        return side.login(session);
    }

    /**
     * 手机后台账号密码登录
     * 此接口用于手机管理端使用账号密码登录，返回携带访问令牌且禁止缓存的移动端会话信息
     *
     * @param body 登录参数对象，包含账号、密码及图形验证码等信息
     * @param request 当前 HTTP 请求对象，用于记录登录环境与限流校验
     * @return 包含手机端令牌与会话信息的响应结果 {@link MobileSessionVO}
     */
    @PostMapping("/mobile-admin/auth/login")
    @RateLimit(value = RateLimitConstant.LOGIN_TOTAL, limit = RateLimitConstant.LOGIN_TOTAL_LIMIT)
    public ResponseEntity<Result<MobileSessionVO>> mobileLogin(@Valid @RequestBody LoginDTO body,
            HttpServletRequest request) {
        log.info("手机后台账号密码登录");
        return mobileSession(authService.mobileLogin(body, request));
    }

    /**
     * 发送手机后台登录邮箱验证码
     * 此接口用于向指定管理员邮箱发送手机后台登录所需的动态验证码，受全局登录限流策略保护
     *
     * @param body 邮箱地址参数对象，包含接收验证码的邮箱地址
     * @param request 当前 HTTP 请求对象，用于客户端 IP 识别与频率控制
     * @return 统一响应结果，发送成功时数据为 null
     */
    @PostMapping("/mobile-admin/auth/email-code")
    @RateLimit(value = RateLimitConstant.LOGIN_TOTAL, limit = RateLimitConstant.LOGIN_TOTAL_LIMIT)
    public Result<Void> mobileEmailCode(@Valid @RequestBody EmailAddressDTO body,
            HttpServletRequest request) {
        log.info("发送手机后台登录邮箱验证码");
        authService.sendMobileEmailCode(body, request);
        return Result.ok(null);
    }

    /**
     * 手机后台邮箱验证码登录
     * 此接口用于手机管理端通过邮箱与验证码登录，校验通过后签发移动端令牌并返回会话信息
     *
     * @param body 邮箱登录参数对象，包含邮箱地址与验证码
     * @param request 当前 HTTP 请求对象，用于记录客户端环境与安全审计
     * @return 包含手机端令牌与会话信息的响应结果 {@link MobileSessionVO}
     */
    @PostMapping("/mobile-admin/auth/email-login")
    @RateLimit(value = RateLimitConstant.LOGIN_TOTAL, limit = RateLimitConstant.LOGIN_TOTAL_LIMIT)
    public ResponseEntity<Result<MobileSessionVO>> mobileEmailLogin(@Valid @RequestBody EmailLoginDTO body,
            HttpServletRequest request) {
        log.info("手机后台邮箱验证码登录");
        return mobileSession(authService.mobileEmailLogin(body, request));
    }

    /**
     * 组装手机会话响应并禁止缓存
     * 此辅助方法用于将登录会话转换为手机端响应对象，并添加 no-store 缓存控制头防止令牌被代理或客户端缓存
     *
     * @param session 已创建的登录会话对象，包含访问令牌、过期时间与用户信息
     * @return 包含手机会话数据 {@link MobileSessionVO} 且禁止缓存的 HTTP 响应
     */
    private ResponseEntity<Result<MobileSessionVO>> mobileSession(LoginSession session) {
        // 1. 提取会话视图数据
        SessionVO response = session.response();
        // 2. 组装手机端会话响应并设置禁止缓存头
        return ResponseEntity.ok().header(HttpHeaders.CACHE_CONTROL, HttpConstant.CACHE_NO_STORE)
                .body(Result.ok(new MobileSessionVO(session.token(), response.getExpiresIn(), response.getUser())));
    }

    /**
     * 发送后台登录邮箱验证码
     * 此接口用于向管理后台账号邮箱发送登录验证码，受全局登录限流策略保护
     *
     * @param body 邮箱地址参数对象，包含接收验证码的管理员邮箱
     * @param request 当前 HTTP 请求对象，用于风控与频率限制
     * @return 统一响应结果，发送成功时数据为 null
     */
    @PostMapping("/admin/auth/email-code")
    @RateLimit(value = RateLimitConstant.LOGIN_TOTAL, limit = RateLimitConstant.LOGIN_TOTAL_LIMIT)
    public Result<Void> adminEmailCode(@Valid @RequestBody EmailAddressDTO body,
            HttpServletRequest request) {
        log.info("发送后台登录邮箱验证码");
        authService.sendAdminEmailCode(body, request);
        return Result.ok(null);
    }

    /**
     * 发送博客端注册或登录邮箱验证码
     * 此接口用于博客前台根据业务用途（注册或登录）向用户邮箱发送一次性验证码
     *
     * @param body 邮箱验证码请求参数对象，包含目标邮箱地址与验证码用途
     * @param request 当前 HTTP 请求对象，用于提取客户端信息与频率限制
     * @return 统一响应结果，发送成功时数据为 null
     */
    @PostMapping("/blog/auth/email-code")
    public Result<Void> blogEmailCode(@Valid @RequestBody EmailCodeDTO body,
            HttpServletRequest request) {
        log.info("发送博客端邮箱验证码: purpose={}", body.getPurpose());
        authService.sendBlogEmailCode(body, request);
        return Result.ok(null);
    }

    /**
     * 邮箱验证码登录
     * 此接口用于管理后台和博客前台通过邮箱验证码登录，校验通过后签发对应端的登录 Cookie 与会话信息
     *
     * @param body 邮箱登录参数对象，包含邮箱地址与一次性验证码
     * @param request 当前 HTTP 请求对象，用于识别请求所属端及客户端环境
     * @return 包含登录 Cookie 响应头与会话资料 {@link SessionVO} 的响应结果
     */
    @PostMapping({"/admin/auth/email-login", "/blog/auth/email-login"})
    @RateLimit(value = RateLimitConstant.LOGIN_TOTAL, limit = RateLimitConstant.LOGIN_TOTAL_LIMIT)
    public ResponseEntity<Result<SessionVO>> emailLogin(@Valid @RequestBody EmailLoginDTO body,
            HttpServletRequest request) {
        log.info("邮箱验证码登录");
        // 1. 根据请求路径解析所属端（管理后台或博客前台）
        WebSession side = WebSession.forPath(request.getServletPath());
        // 2. 校验邮箱验证码并创建登录会话
        LoginSession session = authService.emailLogin(body, side, request);
        // 3. 写入对应端的登录 Cookie 并返回会话信息
        return side.login(session);
    }

    /**
     * 退出登录
     * 此接口用于撤销当前端（管理后台或博客前台）的登录会话，并下发清除登录 Cookie 的响应头
     *
     * @param request 当前 HTTP 请求对象，用于识别需要退出登录的所属端
     * @return 包含清除 Cookie 响应头的统一成功结果
     */
    @PostMapping({"/admin/auth/logout", "/blog/auth/logout"})
    public ResponseEntity<Result<Void>> logout(HttpServletRequest request) {
        log.info("用户退出登录");
        // 1. 根据请求路径解析所属端
        WebSession side = WebSession.forPath(request.getServletPath());
        // 2. 注销当前登录会话并清除对应端登录 Cookie
        authService.logout();
        return side.clearLoginCookie();
    }

    /**
     * 查询可用的第三方登录平台
     * 此接口用于获取当前访问端（管理后台或博客前台）已启用且支持展示的第三方 OAuth 登录平台列表
     *
     * @param request 当前 HTTP 请求对象，用于识别当前访问的端类型
     * @return 统一响应结果，包含可用第三方平台信息列表 {@link ProviderVO}
     */
    @GetMapping({"/admin/auth/oauth/providers", "/blog/auth/oauth/providers"})
    public Result<List<ProviderVO>> providers(HttpServletRequest request) {
        log.info("查询可用的第三方登录平台");
        // 1. 根据请求路径解析所属端
        WebSession side = WebSession.forPath(request.getServletPath());
        // 2. 查询并返回该端启用的第三方登录平台列表
        return Result.ok(authService.listProviders(side));
    }

    /**
     * 发起第三方授权并写入浏览器流程 Cookie
     * 此接口用于启动第三方 OAuth 登录或账号绑定流程，返回第三方跳转地址并下发防 CSRF 的浏览器流程标识 Cookie
     *
     * @param source 第三方平台标识（如 GITHUB 等）
     * @param body 授权操作参数对象，指定登录或绑定等操作类型与回调目标
     * @param request 当前 HTTP 请求对象，用于识别所属端及安全上下文
     * @param browser 已有 OAuth 浏览器标识 Cookie 值，首次发起时可为空
     * @return 包含 Set-Cookie 响应头以及授权地址与有效期的响应结果 {@link OAuthAuthorizeVO}
     */
    @PostMapping({"/admin/auth/oauth/{source}/authorize", "/blog/auth/oauth/{source}/authorize"})
    public ResponseEntity<Result<OAuthAuthorizeVO>> authorize(@PathVariable String source,
            @Valid @RequestBody OAuthAuthorizeDTO body,
            HttpServletRequest request,
            @CookieValue(value = BROWSER_COOKIE, required = false) String browser) {
        log.info("发起第三方授权: source={}, operation={}", source, body.getOperation());
        // 1. 解析所属端并生成第三方授权会话与跳转参数
        WebSession side = WebSession.forPath(request.getServletPath());
        OAuthAuthorizeSession authorizeSession = authService.authorize(side, source, body, request, browser);
        // 2. 构造浏览器流程标识 Cookie（仅用于绑定授权浏览器，有效期 10 分钟）
        ResponseCookie cookie = ResponseCookie.from(BROWSER_COOKIE, authorizeSession.browserId())
                .secure(true)
                .httpOnly(true)
                .sameSite("Lax")
                .path("/")
                .maxAge(Duration.ofSeconds(600))
                .build();
        // 3. 写入 Cookie 响应头并返回授权地址
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, cookie.toString())
                .body(Result.ok(authorizeSession.authorize()));
    }

    /**
     * 校验第三方回调请求的发行方参数
     * 此预处理方法用于在进入控制器方法前拦截非法的 iss 参数，确保仅 GitHub 回调可携带唯一的合法发行方标识
     *
     * @param source 路径中的第三方平台标识，非平台路径请求时可为空
     * @param request 当前 HTTP 请求对象，用于读取请求路径与 iss 查询参数
     */
    @ModelAttribute
    void validateIssuer(@PathVariable(required = false) String source, HttpServletRequest request) {
        // 1. 提取请求中的所有 iss 查询参数
        String[] issuers = request.getParameterValues("iss");
        // 2. 仅允许 GitHub 回调携带唯一且匹配的官方发行方标识
        if (issuers != null && (issuers.length != 1 || !"GITHUB".equals(source)
                || !request.getServletPath().endsWith("/callback")
                || !"https://github.com/login/oauth".equals(issuers[0]))) {
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCodeConstant.VALIDATION_ERROR,
                    MessageConstant.OAUTH_ISSUER_MISMATCH);
        }
    }

    /**
     * 处理第三方授权回调并重定向到固定完成页
     * 此接口用于接收第三方 OAuth 平台回跳参数，完成状态核验与票据签发后通过 303 重定向跳转至前端完成页
     *
     * @param source 第三方平台标识
     * @param state 授权流程防伪随机状态码
     * @param code 第三方平台返回的临时授权码，授权失败时可为空
     * @param error 第三方平台返回的错误码，授权成功时为空
     * @param errorDescription 第三方平台返回的错误描述，仅接收不向客户端透传
     * @param issuer 第三方平台发行方标识，已在回调绑定前通过前置方法校验
     * @param request 当前 HTTP 请求对象，用于识别回调所属端
     * @param browser 当前浏览器流程标识 Cookie 值，用于校验发起与回调为同一浏览器
     * @return HTTP 303 重定向响应，Location 指向前端授权完成页
     */
    @GetMapping({"/admin/auth/oauth/{source}/callback", "/blog/auth/oauth/{source}/callback"})
    @RateLimit(value = "oauth-callback", limit = 30)
    public ResponseEntity<Void> callback(@PathVariable String source,
            @RequestParam(required = false) String state,
            @RequestParam(required = false) String code,
            @RequestParam(required = false) String error,
            @RequestParam(name = "error_description", required = false) String errorDescription,
            @RequestParam(name = "iss", required = false) String issuer,
            HttpServletRequest request,
            @CookieValue(value = BROWSER_COOKIE, required = false) String browser) {
        log.info("处理第三方授权回调: source={}", source);
        // 1. 解析所属端并处理第三方回调，生成重定向目标地址
        WebSession side = WebSession.forPath(request.getServletPath());
        String redirect = authService.callback(side, source, state, code, error, browser);
        // 2. 返回 303 重定向响应至固定完成页
        return ResponseEntity.status(303).location(URI.create(redirect)).build();
    }

    /**
     * 兑换第三方授权一次性结果票据
     * 此接口用于在前端完成页凭一次性票据换取最终授权结果，若为登录操作则同时下发登录 Cookie
     *
     * @param body 授权结果票据参数对象
     * @param request 当前 HTTP 请求对象，用于识别请求所属端与客户端环境
     * @param browser 当前浏览器流程标识 Cookie 值，用于校验浏览器一致性
     * @return 登录结果（含登录 Cookie 与 {@link OAuthLoginResultVO}）或第三方绑定等操作结果
     */
    @PostMapping({"/admin/auth/oauth/exchange", "/blog/auth/oauth/exchange"})
    public ResponseEntity<Result<?>> exchange(@Valid @RequestBody OAuthExchangeDTO body,
            HttpServletRequest request,
            @CookieValue(value = BROWSER_COOKIE, required = false) String browser) {
        log.info("兑换第三方授权票据");
        // 1. 解析所属端并兑换一次性授权票据
        WebSession side = WebSession.forPath(request.getServletPath());
        Object result = authService.exchange(side, body, request, browser);
        // 2. 若结果为登录会话，则签发登录 Cookie 并封装登录响应
        if (result instanceof LoginSession login) {
            OAuthLoginResultVO loginResult = OAuthLoginResultVO.builder().operation("LOGIN").session(login.response()).build();
            return ResponseEntity.ok()
                    .header(HttpHeaders.SET_COOKIE, side.issue(login))
                    .body(Result.ok(loginResult));
        }
        // 3. 否则直接返回第三方绑定等其他操作结果
        return ResponseEntity.ok().body(Result.ok(result));
    }
}
