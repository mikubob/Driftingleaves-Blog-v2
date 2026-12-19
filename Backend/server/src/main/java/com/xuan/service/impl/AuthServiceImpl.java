package com.xuan.service.impl;

import com.xuan.constant.ErrorCodeConstant;
import com.xuan.dto.AdminEmailCodeDTO;
import com.xuan.dto.EmailCodeDTO;
import com.xuan.dto.EmailLoginDTO;
import com.xuan.dto.LoginDTO;
import com.xuan.dto.OAuthAuthorizeDTO;
import com.xuan.dto.OAuthExchangeDTO;
import com.xuan.dto.RegisterDTO;
import com.xuan.exception.BusinessException;
import com.xuan.integration.AuthRateLimiter;
import com.xuan.integration.CaptchaStore;
import com.xuan.integration.JustAuthClient;
import com.xuan.integration.SessionManager;
import com.xuan.model.LoginSession;
import com.xuan.model.OAuthAuthorizeSession;
import com.xuan.security.WebSession;
import com.xuan.service.IAuthService;
import com.xuan.service.IOAuthService;
import com.xuan.service.IUserService;
import com.xuan.utils.TokenUtils;
import com.xuan.vo.MeVO;
import com.xuan.vo.OAuthAuthorizeVO;
import com.xuan.vo.ProviderVO;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/**
 * 处理注册、登录和第三方授权，按请求端校验验证码与会话。
 */
@Service
@RequiredArgsConstructor
public class AuthServiceImpl implements IAuthService {

    private final IUserService userService;
    private final IOAuthService oauthService;
    private final JustAuthClient justAuthClient;
    private final SessionManager sessionManager;
    private final AuthRateLimiter authRateLimiter;
    private final CaptchaStore captchaStore;

    /**
     * 注册用户，先校验限流与图形验证码，再交给用户事务创建账号。
     *
     * @param body 注册参数
     * @param request 当前 HTTP 请求
     * @param browser OAuth 浏览器标识，可为空
     * @return 注册成功后的本人资料
     */
    @Override
    public MeVO register(RegisterDTO body, HttpServletRequest request, String browser) {
        // 1. 注册写库前先检查 IP 和浏览器对应的请求次数，并校验图形验证码。
        authRateLimiter.register(request, browser);
        verifyCaptcha(request);

        // 2. 交给用户业务事务创建账号，注册时不自动登录。
        return userService.register(body);
    }

    /**
     * 用户名密码登录，先校验限流与图形验证码，仅在凭据错误时累计失败次数。
     *
     * @param body 登录参数
     * @param side 登录端标识
     * @param request 当前 HTTP 请求
     * @return 登录会话结果
     */
    @Override
    public LoginSession login(LoginDTO body, WebSession side, HttpServletRequest request) {
        return login(body, request, side.timeoutSeconds(), false);
    }

    /**
     * 校验手机端图形验证码，再按后台权限签发手机会话。
     *
     * @param body 用户名和密码
     * @param request 当前 HTTP 请求
     * @return 手机端独立会话及用户资料
     */
    @Override
    public LoginSession mobileLogin(LoginDTO body, HttpServletRequest request) {
        return login(body, request, SessionManager.MOBILE_TIMEOUT_SECONDS, true);
    }

    /**
     * 校验本端图形验证码和账号密码，仅凭据错误时累计登录失败次数。
     *
     * @param body 用户名和密码
     * @param request 当前 HTTP 请求
     * @param timeoutSeconds 当前端的会话有效秒数
     * @param mobile 是否来自手机端
     * @return 当前端独立会话及用户资料
     */
    private LoginSession login(LoginDTO body, HttpServletRequest request,
            int timeoutSeconds, boolean mobile) {
        // 1. 先检查失败次数是否超限，再校验图形验证码。
        authRateLimiter.checkLogin(request, body.getUsername());
        verifyCaptcha(request, mobile);

        // 2. 校验凭据并签发会话，仅凭据错误才计入密码输错次数。
        try {
            return userService.login(body, timeoutSeconds, mobile);
        } catch (BusinessException exception) {
            if (ErrorCodeConstant.AUTH_FAILED.equals(exception.getCode())) {
                authRateLimiter.loginFailed(request, body.getUsername());
            }
            throw exception;
        }
    }

    /**
     * 发送后台登录邮箱验证码，先校验失败次数、图形验证码和发送频率。
     *
     * @param body 邮箱验证码请求参数
     * @param request 当前 HTTP 请求
     */
    @Override
    public void sendAdminEmailCode(AdminEmailCodeDTO body, HttpServletRequest request) {
        sendAdminEmailCode(body, request, false);
    }

    /**
     * 发送手机后台登录邮箱验证码。
     *
     * @param body 后台登录邮箱
     * @param request 当前 HTTP 请求
     */
    @Override
    public void sendMobileEmailCode(AdminEmailCodeDTO body, HttpServletRequest request) {
        sendAdminEmailCode(body, request, true);
    }

    /**
     * 发送后台邮箱验证码，网页端和手机端分别校验各自的图形验证码。
     *
     * @param body 后台登录邮箱
     * @param request 当前 HTTP 请求
     * @param mobile 是否来自手机端
     */
    private void sendAdminEmailCode(AdminEmailCodeDTO body, HttpServletRequest request,
            boolean mobile) {
        // 1. 先检查登录失败次数和本端图形验证码，再检查邮箱发送频率。
        authRateLimiter.checkLogin(request, body.getEmail());
        verifyCaptcha(request, mobile);
        authRateLimiter.email(request, body.getEmail());

        // 2. 仅凭据错误计入登录失败次数，其他异常直接抛出。
        try {
            userService.sendAdminEmailCode(body);
        } catch (BusinessException exception) {
            if (ErrorCodeConstant.AUTH_FAILED.equals(exception.getCode())) {
                authRateLimiter.loginFailed(request, body.getEmail());
            }
            throw exception;
        }
    }

    /**
     * 发送博客端注册或登录邮箱验证码，先校验图形验证码和发送频率。
     *
     * @param body 邮箱验证码请求参数
     * @param request 当前 HTTP 请求
     */
    @Override
    public void sendBlogEmailCode(EmailCodeDTO body, HttpServletRequest request) {
        // 1. 校验图形验证码后再检查邮箱发送频率。
        verifyCaptcha(request);
        authRateLimiter.email(request, body.getEmail());

        // 2. 按博客端请求的用途发送验证码。
        userService.sendEmailCode(body);
    }

    /**
     * 邮箱验证码登录，先校验失败次数与图形验证码，凭据或验证码错误时累计失败次数。
     *
     * @param body 邮箱登录参数
     * @param side 登录端标识
     * @param request 当前 HTTP 请求
     * @return 登录会话结果
     */
    @Override
    public LoginSession emailLogin(EmailLoginDTO body, WebSession side, HttpServletRequest request) {
        return emailLogin(body, request, side.timeoutSeconds(), false);
    }

    /**
     * 校验手机邮箱登录凭据并签发手机会话。
     *
     * @param body 邮箱和登录验证码
     * @param request 当前 HTTP 请求
     * @return 手机端独立会话及用户资料
     */
    @Override
    public LoginSession mobileEmailLogin(EmailLoginDTO body, HttpServletRequest request) {
        return emailLogin(body, request, SessionManager.MOBILE_TIMEOUT_SECONDS, true);
    }

    /**
     * 校验本端图形验证码，按邮箱累计登录失败次数。
     *
     * @param body 邮箱和登录验证码
     * @param request 当前 HTTP 请求
     * @param timeoutSeconds 当前端的会话有效秒数
     * @param mobile 是否来自手机端
     * @return 当前端独立会话及用户资料
     */
    private LoginSession emailLogin(EmailLoginDTO body, HttpServletRequest request,
            int timeoutSeconds, boolean mobile) {
        // 1. 检查邮箱登录失败次数，再校验本端图形验证码。
        authRateLimiter.checkLogin(request, body.getEmail());
        verifyCaptcha(request, mobile);

        // 2. 凭据错误和邮箱验证码无效都计入登录失败次数。
        try {
            return userService.loginEmail(body, timeoutSeconds, mobile);
        } catch (BusinessException exception) {
            if (ErrorCodeConstant.AUTH_FAILED.equals(exception.getCode())
                    || ErrorCodeConstant.EMAIL_CODE_INVALID.equals(exception.getCode())) {
                authRateLimiter.loginFailed(request, body.getEmail());
            }
            throw exception;
        }
    }

    /**
     * 撤销当前端登录会话。
     */
    @Override
    public void logout() {
        sessionManager.logout();
    }

    /**
     * 查询当前端可用的第三方登录平台，只返回平台标识和展示名称。
     *
     * @param side 登录端标识
     * @return 可用平台列表
     */
    @Override
    public List<ProviderVO> listProviders(WebSession side) {
        // 1. 按当前站点筛选已启用的平台。
        List<JustAuthClient.Provider> enabledProviders = justAuthClient.providers(side.site());

        // 2. 只返回平台标识和展示名称。
        List<ProviderVO> result = new ArrayList<>(enabledProviders.size());
        for (JustAuthClient.Provider provider : enabledProviders) {
            result.add(ProviderVO.builder()
                    .source(provider.source())
                    .displayName(provider.displayName())
                    .build());
        }

        return result;
    }

    /**
     * 发起第三方授权，绑定时先校验原会话与预期账号，再生成或复用浏览器标识并限流。
     *
     * @param side 登录端标识
     * @param source 平台标识
     * @param body 授权操作参数
     * @param request 当前 HTTP 请求
     * @param browser 已有浏览器标识，可为空
     * @return 授权地址信息及浏览器标识
     */
    @Override
    public OAuthAuthorizeSession authorize(WebSession side, String source, OAuthAuthorizeDTO body,
            HttpServletRequest request, String browser) {
        // 1. 绑定时核对页面预期账号，后台还需检查认证状态。
        if (body.getOperation() == OAuthAuthorizeDTO.Operation.BIND) {
            if (side == WebSession.ADMIN) {
                sessionManager.requireAdminAuthentication();
            }
            WebSession.requireExpectedUser(request.getHeader(WebSession.EXPECTED_USER),
                    sessionManager.currentUserId());
        }

        // 2. 复用合法浏览器标识，缺失或格式无效时重新生成。
        String browserId = browser != null && browser.matches("[A-Za-z0-9_-]{43}")
                ? browser
                : TokenUtils.random();

        // 3. 按登录或绑定操作分别限流，再生成第三方授权地址。
        if (body.getOperation() == OAuthAuthorizeDTO.Operation.LOGIN) {
            authRateLimiter.oauthLogin(request, browserId);
        } else {
            authRateLimiter.oauth(request, browserId);
        }

        OAuthAuthorizeVO authorizeVO = oauthService.authorize(side, source, body.getOperation(), browserId);
        return OAuthAuthorizeSession.builder()
                .authorize(authorizeVO)
                .browserId(browserId)
                .build();
    }

    /**
     * 处理第三方授权回调并返回跳转地址。
     *
     * @param side 登录端标识
     * @param source 平台标识
     * @param state 授权流程 state
     * @param code 平台授权码
     * @param error 平台失败标记
     * @param browser 当前浏览器标识
     * @return 发起端回调地址或固定完成页地址
     */
    @Override
    public String callback(WebSession side, String source, String state,
            String code, String error, String browser) {
        return oauthService.callback(side, source, state, code, error, browser);
    }

    /**
     * 兑换第三方授权一次性结果票据，先按 IP 和浏览器限流。
     *
     * @param side 登录端标识
     * @param body 兑换票据参数
     * @param request 当前 HTTP 请求
     * @param browser 当前浏览器标识
     * @return 登录会话结果或绑定结果
     */
    @Override
    public Object exchange(WebSession side, OAuthExchangeDTO body, HttpServletRequest request, String browser) {
        // 1. 兑换前按 IP 和可用的浏览器标识限流。
        authRateLimiter.oauth(request, browser);

        // 2. 将页面预期账号交给授权服务，绑定时核对原会话。
        String expectedUserId = request.getHeader(WebSession.EXPECTED_USER);
        return oauthService.exchange(side, body.getTicket(), browser, expectedUserId);
    }

    /**
     * 从请求头读取并校验图形验证码。
     *
     * @param request 当前 HTTP 请求
     * @param mobile 是否使用手机端图形验证码
     */
    private void verifyCaptcha(HttpServletRequest request, boolean mobile) {
        if (mobile) {
            captchaStore.verifyMobile(request.getHeader("X-Captcha-Id"),
                    request.getHeader("X-Captcha-Code"));
            return;
        }
        verifyCaptcha(request);
    }

    /**
     * 读取请求头并校验网页端图形验证码。
     *
     * @param request 当前 HTTP 请求
     */
    private void verifyCaptcha(HttpServletRequest request) {
        captchaStore.verify(request.getHeader("X-Captcha-Id"),
                request.getHeader("X-Captcha-Code"));
    }
}
