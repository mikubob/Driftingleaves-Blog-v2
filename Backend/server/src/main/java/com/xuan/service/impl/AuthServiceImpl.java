package com.xuan.service.impl;

import com.xuan.config.OAuthConfiguration;
import com.xuan.config.RateLimitConfiguration;
import com.xuan.constant.ErrorCodeConstant;
import com.xuan.context.WebSession;
import com.xuan.dto.EmailAddressDTO;
import com.xuan.dto.EmailCodeDTO;
import com.xuan.dto.EmailLoginDTO;
import com.xuan.dto.LoginDTO;
import com.xuan.dto.OAuthAuthorizeDTO;
import com.xuan.dto.OAuthExchangeDTO;
import com.xuan.dto.RegisterDTO;
import com.xuan.enumeration.OAuthOperation;
import com.xuan.exception.BusinessException;
import com.xuan.service.IAuthService;
import com.xuan.service.IAuthService.OAuthAuthorizeSession;
import com.xuan.service.ICaptchaService;
import com.xuan.service.IOAuthService;
import com.xuan.service.IUserService;
import com.xuan.utils.SessionUtils;
import com.xuan.utils.SessionUtils.LoginSession;
import com.xuan.utils.TokenUtils;
import com.xuan.vo.MeVO;
import com.xuan.vo.OAuthAuthorizeVO;
import com.xuan.vo.ProviderVO;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/** 处理注册、登录和第三方授权，按请求端校验验证码与会话。 */
@Service
@RequiredArgsConstructor
public class AuthServiceImpl implements IAuthService {

    private final IUserService userService;
    private final IOAuthService oauthService;
    private final OAuthConfiguration oauthConfiguration;
    private final SessionUtils sessionUtils;
    private final RateLimitConfiguration rateLimits;
    private final ICaptchaService captchaService;

    /** 注册用户，先校验限流与图形验证码，再交给用户事务创建账号。 */
    @Override
    public MeVO register(RegisterDTO body, HttpServletRequest request, String browser) {
        // 注册写库前先检查 IP 和浏览器对应的请求次数，并校验图形验证码。
        rateLimits.register(request, browser);
        verifyCaptcha(request);

        // 交给用户业务事务创建账号，注册时不自动登录。
        return userService.register(body);
    }

    /** 用户名密码登录，先校验限流与图形验证码，仅在凭据错误时累计失败次数。 */
    @Override
    public LoginSession login(LoginDTO body, WebSession side, HttpServletRequest request) {
        return login(body, request, side.timeoutSeconds(), false);
    }

    /** 校验手机端图形验证码，再按后台权限签发手机会话。 */
    @Override
    public LoginSession mobileLogin(LoginDTO body, HttpServletRequest request) {
        return login(body, request, SessionUtils.MOBILE_TIMEOUT_SECONDS, true);
    }

    /** 校验本端图形验证码和账号密码，仅凭据错误时累计登录失败次数。 */
    private LoginSession login(LoginDTO body, HttpServletRequest request,
            int timeoutSeconds, boolean mobile) {
        // 先检查失败次数是否超限，再校验图形验证码。
        rateLimits.checkLogin(request, body.getUsername());
        verifyCaptcha(request, mobile);

        // 校验凭据并签发会话，仅凭据错误才计入密码输错次数。
        try {
            return userService.login(body, timeoutSeconds, mobile);
        } catch (BusinessException exception) {
            if (ErrorCodeConstant.AUTH_FAILED.equals(exception.getCode())) {
                rateLimits.loginFailed(request, body.getUsername());
            }
            throw exception;
        }
    }

    /** 发送后台登录邮箱验证码，先校验失败次数、图形验证码和发送频率。 */
    @Override
    public void sendAdminEmailCode(EmailAddressDTO body, HttpServletRequest request) {
        sendAdminEmailCode(body, request, false);
    }

    /** 发送手机后台登录邮箱验证码。 */
    @Override
    public void sendMobileEmailCode(EmailAddressDTO body, HttpServletRequest request) {
        sendAdminEmailCode(body, request, true);
    }

    /** 发送后台邮箱验证码，网页端和手机端分别校验各自的图形验证码。 */
    private void sendAdminEmailCode(EmailAddressDTO body, HttpServletRequest request,
            boolean mobile) {
        // 先检查登录失败次数和本端图形验证码，再检查邮箱发送频率。
        rateLimits.checkLogin(request, body.getEmail());
        verifyCaptcha(request, mobile);
        rateLimits.email(request, body.getEmail());

        // 仅凭据错误计入登录失败次数，其他异常直接抛出。
        try {
            userService.sendAdminEmailCode(body);
        } catch (BusinessException exception) {
            if (ErrorCodeConstant.AUTH_FAILED.equals(exception.getCode())) {
                rateLimits.loginFailed(request, body.getEmail());
            }
            throw exception;
        }
    }

    /** 发送博客端注册或登录邮箱验证码，先校验图形验证码和发送频率。 */
    @Override
    public void sendBlogEmailCode(EmailCodeDTO body, HttpServletRequest request) {
        verifyCaptcha(request);
        rateLimits.email(request, body.getEmail());

        userService.sendEmailCode(body);
    }

    /** 邮箱验证码登录，先校验失败次数与图形验证码，凭据或验证码错误时累计失败次数。 */
    @Override
    public LoginSession emailLogin(EmailLoginDTO body, WebSession side, HttpServletRequest request) {
        return emailLogin(body, request, side.timeoutSeconds(), false);
    }

    /** 校验手机邮箱登录凭据并签发手机会话。 */
    @Override
    public LoginSession mobileEmailLogin(EmailLoginDTO body, HttpServletRequest request) {
        return emailLogin(body, request, SessionUtils.MOBILE_TIMEOUT_SECONDS, true);
    }

    /** 校验本端图形验证码，按邮箱累计登录失败次数。 */
    private LoginSession emailLogin(EmailLoginDTO body, HttpServletRequest request,
            int timeoutSeconds, boolean mobile) {
        // 检查邮箱登录失败次数，再校验本端图形验证码。
        rateLimits.checkLogin(request, body.getEmail());
        verifyCaptcha(request, mobile);

        // 凭据错误和邮箱验证码无效都计入登录失败次数。
        try {
            return userService.loginEmail(body, timeoutSeconds, mobile);
        } catch (BusinessException exception) {
            if (ErrorCodeConstant.AUTH_FAILED.equals(exception.getCode())
                    || ErrorCodeConstant.EMAIL_CODE_INVALID.equals(exception.getCode())) {
                rateLimits.loginFailed(request, body.getEmail());
            }
            throw exception;
        }
    }

    /** 撤销当前端登录会话。 */
    @Override
    public void logout() {
        sessionUtils.logout();
    }

    /** 查询当前端可用的第三方登录平台，只返回平台标识和展示名称。 */
    @Override
    public List<ProviderVO> listProviders(WebSession side) {
        List<OAuthConfiguration.Provider> enabledProviders = oauthConfiguration.providers(side.site());

        // 只返回平台标识和展示名称。
        List<ProviderVO> result = new ArrayList<>(enabledProviders.size());
        for (OAuthConfiguration.Provider provider : enabledProviders) {
            result.add(ProviderVO.builder()
                    .source(provider.source())
                    .displayName(provider.displayName())
                    .build());
        }

        return result;
    }

    /** 发起第三方授权，绑定时先校验原会话与预期账号，再生成或复用浏览器标识并限流。 */
    @Override
    public OAuthAuthorizeSession authorize(WebSession side, String source, OAuthAuthorizeDTO body,
            HttpServletRequest request, String browser) {
        // 绑定时核对页面预期账号，后台还需检查认证状态。
        if (body.getOperation() == OAuthOperation.BIND) {
            if (side == WebSession.ADMIN) {
                sessionUtils.requireAdminAuthentication();
            }
            WebSession.requireExpectedUser(request.getHeader(WebSession.EXPECTED_USER),
                    sessionUtils.currentUserId());
        }

        // 复用合法浏览器标识，缺失或格式无效时重新生成。
        String browserId = browser != null && browser.matches("[A-Za-z0-9_-]{43}")
                ? browser
                : TokenUtils.random();

        // 按登录或绑定操作分别限流，再生成第三方授权地址。
        if (body.getOperation() == OAuthOperation.LOGIN) {
            rateLimits.oauthLogin(request, browserId);
        } else {
            rateLimits.oauth(request, browserId);
        }

        OAuthAuthorizeVO authorizeVO = oauthService.authorize(side, source, body.getOperation(), browserId);
        return new OAuthAuthorizeSession(authorizeVO, browserId);
    }

    /** 处理第三方授权回调并返回跳转地址。 */
    @Override
    public String callback(WebSession side, String source, String state,
            String code, String error, String browser) {
        return oauthService.callback(side, source, state, code, error, browser);
    }

    /** 兑换第三方授权一次性结果票据，先按 IP 和浏览器限流。 */
    @Override
    public Object exchange(WebSession side, OAuthExchangeDTO body, HttpServletRequest request, String browser) {
        // 兑换前按 IP 和可用的浏览器标识限流。
        rateLimits.oauth(request, browser);

        // 将页面预期账号交给授权服务，绑定时核对原会话。
        String expectedUserId = request.getHeader(WebSession.EXPECTED_USER);
        return oauthService.exchange(side, body.getTicket(), browser, expectedUserId);
    }

    /** 从请求头读取并校验图形验证码。 */
    private void verifyCaptcha(HttpServletRequest request, boolean mobile) {
        if (mobile) {
            captchaService.verifyMobile(request.getHeader("X-Captcha-Id"),
                    request.getHeader("X-Captcha-Code"));
            return;
        }
        verifyCaptcha(request);
    }

    /** 读取请求头并校验网页端图形验证码。 */
    private void verifyCaptcha(HttpServletRequest request) {
        captchaService.verify(request.getHeader("X-Captcha-Id"),
                request.getHeader("X-Captcha-Code"));
    }
}
