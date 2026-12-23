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

/**
 * 认证服务实现类
 * 处理注册、登录和退出，区分网页与手机会话，并提供第三方授权和票据兑换入口。
 */
@Service
@RequiredArgsConstructor
public class AuthServiceImpl implements IAuthService {

    /**
     * 用户服务接口，用于执行账号注册、凭据验证与邮件验证码发送
     */
    private final IUserService userService;

    /**
     * 第三方 OAuth 授权服务接口
     */
    private final IOAuthService oauthService;

    /**
     * 第三方登录平台配置，用于获取各站点已启用的登录平台
     */
    private final OAuthConfiguration oauthConfiguration;

    /**
     * 会话工具类，用于读取当前登录用户、校验后台认证状态及执行登出
     */
    private final SessionUtils sessionUtils;

    /**
     * 限流配置组件，用于控制注册、登录、邮件发送与 OAuth 授权频率
     */
    private final RateLimitConfiguration rateLimits;

    /**
     * 验证码服务接口，用于核验网页端与手机端图形验证码
     */
    private final ICaptchaService captchaService;

    /**
     * 注册新用户账号
     * 先按 IP 与浏览器标识检查注册频率并校验图形验证码，再交由用户服务事务落库，注册成功后不自动登录
     *
     * @param body    注册请求参数
     * @param request 当前 HTTP 请求
     * @param browser 浏览器标识
     * @return 新建用户的个人资料视图
     */
    @Override
    public MeVO register(RegisterDTO body, HttpServletRequest request, String browser) {
        // 1. 写库前先执行注册频率限制检查，并核验请求头中的图形验证码
        rateLimits.register(request, browser);
        verifyCaptcha(request);

        // 2. 交由用户服务在事务内创建账号（注册完成不签发登录会话）
        return userService.register(body);
    }

    /**
     * 网页端用户名密码登录
     * 先校验登录失败限流与图形验证码，仅在凭据错误时累计失败次数
     *
     * @param body    登录凭据参数
     * @param side    当前请求的站点端类型
     * @param request 当前 HTTP 请求
     * @return 签发的登录会话信息
     */
    @Override
    public LoginSession login(LoginDTO body, WebSession side, HttpServletRequest request) {
        return login(body, request, side.timeoutSeconds(), false);
    }

    /**
     * 手机管理端用户名密码登录
     * 校验手机端独立图形验证码后，按后台权限签发手机端登录会话
     *
     * @param body    登录凭据参数
     * @param request 当前 HTTP 请求
     * @return 签发的手机端登录会话信息
     */
    @Override
    public LoginSession mobileLogin(LoginDTO body, HttpServletRequest request) {
        return login(body, request, SessionUtils.MOBILE_TIMEOUT_SECONDS, true);
    }

    /**
     * 执行用户名密码登录公共流程
     * 按请求端校验对应图形验证码与账号密码，仅在认证失败时累计该账号的登录错误次数
     *
     * @param body           登录凭据参数
     * @param request        当前 HTTP 请求
     * @param timeoutSeconds 会话超时时长（秒）
     * @param mobile         是否为手机管理端登录
     * @return 签发的登录会话信息
     */
    private LoginSession login(LoginDTO body, HttpServletRequest request,
            int timeoutSeconds, boolean mobile) {
        // 1. 先检查该账号和 IP 的登录失败次数是否超限，再校验对应端的图形验证码
        rateLimits.checkLogin(request, body.getUsername());
        verifyCaptcha(request, mobile);

        // 2. 校验用户名密码并签发会话；仅凭据错误（AUTH_FAILED）才计入失败次数
        try {
            return userService.login(body, timeoutSeconds, mobile);
        } catch (BusinessException exception) {
            if (ErrorCodeConstant.AUTH_FAILED.equals(exception.getCode())) {
                rateLimits.loginFailed(request, body.getUsername());
            }
            throw exception;
        }
    }

    /**
     * 发送网页后台登录邮箱验证码
     * 依次校验登录失败次数、图形验证码和邮箱发送频率
     *
     * @param body    邮箱地址参数
     * @param request 当前 HTTP 请求
     */
    @Override
    public void sendAdminEmailCode(EmailAddressDTO body, HttpServletRequest request) {
        sendAdminEmailCode(body, request, false);
    }

    /**
     * 发送手机管理端登录邮箱验证码
     *
     * @param body    邮箱地址参数
     * @param request 当前 HTTP 请求
     */
    @Override
    public void sendMobileEmailCode(EmailAddressDTO body, HttpServletRequest request) {
        sendAdminEmailCode(body, request, true);
    }

    /**
     * 执行后台邮箱验证码发送公共流程
     * 网页端与手机端分别校验各自的图形验证码，仅账号/权限校验失败时累计登录错误次数
     *
     * @param body    邮箱地址参数
     * @param request 当前 HTTP 请求
     * @param mobile  是否为手机管理端请求
     */
    private void sendAdminEmailCode(EmailAddressDTO body, HttpServletRequest request,
            boolean mobile) {
        // 1. 依次校验登录失败限流、本端图形验证码以及邮箱验证码发送频率
        rateLimits.checkLogin(request, body.getEmail());
        verifyCaptcha(request, mobile);
        rateLimits.email(request, body.getEmail());

        // 2. 调用用户服务发送后台登录验证码，仅认证失败时累计失败次数
        try {
            userService.sendAdminEmailCode(body);
        } catch (BusinessException exception) {
            if (ErrorCodeConstant.AUTH_FAILED.equals(exception.getCode())) {
                rateLimits.loginFailed(request, body.getEmail());
            }
            throw exception;
        }
    }

    /**
     * 发送博客端注册或登录邮箱验证码
     * 先校验图形验证码与发送频率，再委派用户服务发送邮件
     *
     * @param body    邮箱与验证码用途参数
     * @param request 当前 HTTP 请求
     */
    @Override
    public void sendBlogEmailCode(EmailCodeDTO body, HttpServletRequest request) {
        // 1. 核验网页端图形验证码并检查邮箱发送频率限制
        verifyCaptcha(request);
        rateLimits.email(request, body.getEmail());

        // 2. 委派用户服务生成并发送邮件验证码
        userService.sendEmailCode(body);
    }

    /**
     * 网页端邮箱验证码登录
     * 先校验登录失败次数与图形验证码，凭据或邮箱验证码无效时累计失败次数
     *
     * @param body    邮箱验证码登录参数
     * @param side    当前请求的站点端类型
     * @param request 当前 HTTP 请求
     * @return 签发的登录会话信息
     */
    @Override
    public LoginSession emailLogin(EmailLoginDTO body, WebSession side, HttpServletRequest request) {
        return emailLogin(body, request, side.timeoutSeconds(), false);
    }

    /**
     * 手机管理端邮箱验证码登录
     * 校验手机端图形验证码与邮箱登录凭据后签发手机会话
     *
     * @param body    邮箱验证码登录参数
     * @param request 当前 HTTP 请求
     * @return 签发的手机端登录会话信息
     */
    @Override
    public LoginSession mobileEmailLogin(EmailLoginDTO body, HttpServletRequest request) {
        return emailLogin(body, request, SessionUtils.MOBILE_TIMEOUT_SECONDS, true);
    }

    /**
     * 执行邮箱验证码登录公共流程
     * 校验本端图形验证码并按邮箱累计登录失败次数
     *
     * @param body           邮箱验证码登录参数
     * @param request        当前 HTTP 请求
     * @param timeoutSeconds 会话超时时长（秒）
     * @param mobile         是否为手机管理端登录
     * @return 签发的登录会话信息
     */
    private LoginSession emailLogin(EmailLoginDTO body, HttpServletRequest request,
            int timeoutSeconds, boolean mobile) {
        // 1. 检查该邮箱的登录失败次数是否超限，再校验本端图形验证码
        rateLimits.checkLogin(request, body.getEmail());
        verifyCaptcha(request, mobile);

        // 2. 校验邮箱验证码并签发会话；凭据错误和邮箱验证码无效均计入失败次数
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

    /**
     * 退出登录，撤销当前端登录会话
     */
    @Override
    public void logout() {
        sessionUtils.logout();
    }

    /**
     * 查询当前端可用的第三方登录平台列表
     * 仅对外返回平台标识与展示名称，不暴露密钥等敏感配置
     *
     * @param side 当前请求的站点端类型
     * @return 可用第三方平台展示列表
     */
    @Override
    public List<ProviderVO> listProviders(WebSession side) {
        // 1. 获取当前站点端已启用的第三方平台配置
        List<OAuthConfiguration.Provider> enabledProviders = oauthConfiguration.providers(side.site());

        // 2. 提取公开展示字段组装返回列表
        List<ProviderVO> result = new ArrayList<>(enabledProviders.size());
        for (OAuthConfiguration.Provider provider : enabledProviders) {
            result.add(ProviderVO.builder()
                    .source(provider.source())
                    .displayName(provider.displayName())
                    .build());
        }

        return result;
    }

    /**
     * 发起第三方 OAuth 授权请求
     * 绑定操作时先校验原登录会话与页面预期账号，再复用或生成浏览器标识并实施操作限流
     *
     * @param side    当前请求的站点端类型
     * @param source  第三方平台标识
     * @param body    授权操作参数（登录或绑定）
     * @param request 当前 HTTP 请求
     * @param browser 客户端携带的浏览器标识
     * @return 授权跳转地址与生效的浏览器标识
     */
    @Override
    public OAuthAuthorizeSession authorize(WebSession side, String source, OAuthAuthorizeDTO body,
            HttpServletRequest request, String browser) {
        // 1. 若为账号绑定操作，核对页面预期用户 ID；后台端额外要求已通过后台认证
        if (body.getOperation() == OAuthOperation.BIND) {
            if (side == WebSession.ADMIN) {
                sessionUtils.requireAdminAuthentication();
            }
            WebSession.requireExpectedUser(request.getHeader(WebSession.EXPECTED_USER),
                    sessionUtils.currentUserId());
        }

        // 2. 校验并复用合法的浏览器标识，缺失或格式非法时重新生成随机标识
        String browserId = browser != null && browser.matches("[A-Za-z0-9_-]{43}")
                ? browser
                : TokenUtils.random();

        // 3. 区分登录与绑定操作分别实施频率限制
        if (body.getOperation() == OAuthOperation.LOGIN) {
            rateLimits.oauthLogin(request, browserId);
        } else {
            rateLimits.oauth(request, browserId);
        }

        // 4. 生成第三方授权跳转链接并连同浏览器标识一并返回
        OAuthAuthorizeVO authorizeVO = oauthService.authorize(side, source, body.getOperation(), browserId);
        return new OAuthAuthorizeSession(authorizeVO, browserId);
    }

    /**
     * 处理第三方 OAuth 平台授权回调并返回前端跳转地址
     *
     * @param side    当前请求的站点端类型
     * @param source  第三方平台标识
     * @param state   防 CSRF 状态参数
     * @param code    第三方返回的授权码
     * @param error   第三方返回的错误标识
     * @param browser 浏览器标识
     * @return 回调处理后的前端重定向地址
     */
    @Override
    public String callback(WebSession side, String source, String state,
            String code, String error, String browser) {
        return oauthService.callback(side, source, state, code, error, browser);
    }

    /**
     * 兑换第三方授权一次性结果票据
     * 先按客户端 IP 和浏览器标识限流，再透传页面预期账号交由 OAuth 服务完成兑换
     *
     * @param side    当前请求的站点端类型
     * @param body    票据兑换请求参数
     * @param request 当前 HTTP 请求
     * @param browser 浏览器标识
     * @return 票据对应的登录会话或绑定结果
     */
    @Override
    public Object exchange(WebSession side, OAuthExchangeDTO body, HttpServletRequest request, String browser) {
        // 1. 兑换前按 IP 与浏览器标识执行限流保护
        rateLimits.oauth(request, browser);

        // 2. 提取页面预期账号交由授权服务核对原会话并完成票据兑换
        String expectedUserId = request.getHeader(WebSession.EXPECTED_USER);
        return oauthService.exchange(side, body.getTicket(), browser, expectedUserId);
    }

    /**
     * 从请求头读取并校验对应端的图形验证码
     *
     * @param request 当前 HTTP 请求
     * @param mobile  是否为手机管理端请求
     */
    private void verifyCaptcha(HttpServletRequest request, boolean mobile) {
        if (mobile) {
            captchaService.verifyMobile(request.getHeader("X-Captcha-Id"),
                    request.getHeader("X-Captcha-Code"));
            return;
        }
        verifyCaptcha(request);
    }

    /**
     * 从请求头读取并校验网页端图形验证码
     *
     * @param request 当前 HTTP 请求
     */
    private void verifyCaptcha(HttpServletRequest request) {
        captchaService.verify(request.getHeader("X-Captcha-Id"),
                request.getHeader("X-Captcha-Code"));
    }
}
