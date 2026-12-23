package com.xuan.service;

import com.xuan.context.WebSession;
import com.xuan.dto.EmailAddressDTO;
import com.xuan.dto.EmailCodeDTO;
import com.xuan.dto.EmailLoginDTO;
import com.xuan.dto.LoginDTO;
import com.xuan.dto.OAuthAuthorizeDTO;
import com.xuan.dto.OAuthExchangeDTO;
import com.xuan.dto.RegisterDTO;
import com.xuan.utils.SessionUtils.LoginSession;
import com.xuan.vo.MeVO;
import com.xuan.vo.OAuthAuthorizeVO;
import com.xuan.vo.ProviderVO;
import jakarta.servlet.http.HttpServletRequest;

import java.util.List;

/**
 * 认证授权服务接口 - 定义用户注册、多端登录与第三方 OAuth 授权管理相关的业务操作方法
 * 涵盖账密登录、邮箱验证码登录、手机后台独立会话签发以及第三方授权发起、回调与票据兑换协调
 */
public interface IAuthService {

    /**
     * 执行新用户注册流程
     * 先校验请求限流与图形验证码，验证通过后创建账号且不自动签发登录会话
     *
     * @param body 用户注册参数
     * @param request 当前 HTTP 请求对象
     * @param browser OAuth 浏览器随机标识，可为空
     * @return 注册成功后的脱敏用户资料
     */
    MeVO register(RegisterDTO body, HttpServletRequest request, String browser);

    /**
     * 执行网页端用户名密码登录
     * 先校验限流策略与图形验证码，凭据验证失败时累计失败次数，成功后签发对应端会话
     *
     * @param body 用户名与密码登录参数
     * @param side 登录端标识（博客端或后台端）
     * @param request 当前 HTTP 请求对象
     * @return 签发后的登录会话及用户资料
     */
    LoginSession login(LoginDTO body, WebSession side, HttpServletRequest request);

    /**
     * 执行手机后台用户名密码登录
     * 校验手机端独立图形验证码及账号凭据，验证通过后签发手机端独立会话
     *
     * @param body 用户名与密码登录参数
     * @param request 当前 HTTP 请求对象
     * @return 手机端独立会话及用户资料
     */
    LoginSession mobileLogin(LoginDTO body, HttpServletRequest request);

    /**
     * 发送网页后台登录邮箱验证码
     * 按请求限流与账号后台权限前置校验后，通过邮件投递登录验证码
     *
     * @param body 后台登录邮箱参数
     * @param request 当前 HTTP 请求对象
     */
    void sendAdminEmailCode(EmailAddressDTO body, HttpServletRequest request);

    /**
     * 发送手机后台登录邮箱验证码
     * 按请求限流与账号后台权限前置校验后，向目标邮箱投递手机端登录验证码
     *
     * @param body 后台登录邮箱参数
     * @param request 当前 HTTP 请求对象
     */
    void sendMobileEmailCode(EmailAddressDTO body, HttpServletRequest request);

    /**
     * 执行手机后台邮箱验证码登录
     * 依次校验手机端图形验证码与邮件验证码，认证通过后签发手机端独立会话
     *
     * @param body 邮箱及邮件验证码登录参数
     * @param request 当前 HTTP 请求对象
     * @return 手机端独立会话及用户资料
     */
    LoginSession mobileEmailLogin(EmailLoginDTO body, HttpServletRequest request);

    /**
     * 发送博客端注册或登录邮箱验证码
     * 校验限流与图形验证码后，按指定业务用途向目标邮箱发送一次性验证码
     *
     * @param body 邮箱地址与验证码用途参数
     * @param request 当前 HTTP 请求对象
     */
    void sendBlogEmailCode(EmailCodeDTO body, HttpServletRequest request);

    /**
     * 执行网页端邮箱验证码登录
     * 先校验限流策略与图形验证码，验证失败时累计失败次数，成功后签发对应端会话
     *
     * @param body 邮箱及邮件验证码登录参数
     * @param side 登录端标识（博客端或后台端）
     * @param request 当前 HTTP 请求对象
     * @return 签发后的登录会话及用户资料
     */
    LoginSession emailLogin(EmailLoginDTO body, WebSession side, HttpServletRequest request);

    /**
     * 退出当前登录端会话
     * 仅撤销当前请求所属端的有效登录会话，不影响其他端已签发的会话
     */
    void logout();

    /**
     * 查询指定登录端启用的第三方登录平台列表
     * 按服务端配置过滤可用平台，返回供前端展示的平台标识及元信息
     *
     * @param side 登录端标识
     * @return 当前端可用的第三方平台列表
     */
    List<ProviderVO> listProviders(WebSession side);

    /**
     * 发起第三方 OAuth 授权流程
     * 绑定操作时同步校验原登录会话与预期账号，并生成或复用浏览器隔离标识
     *
     * @param side 发起授权的登录端标识
     * @param source 第三方平台标识
     * @param body 授权操作类型及参数
     * @param request 当前 HTTP 请求对象
     * @param browser 请求 Cookie 中已有的浏览器标识，可为空
     * @return 包含授权跳转地址与浏览器标识的会话对象
     */
    OAuthAuthorizeSession authorize(WebSession side, String source, OAuthAuthorizeDTO body,
            HttpServletRequest request, String browser);

    /**
     * 处理第三方平台授权回调并生成目标跳转地址
     * 跨端回调时先转回发起端，同端校验浏览器标识后签发一次性结果票据并返回完成页地址
     *
     * @param side 接收回调的登录端标识
     * @param source 第三方平台标识
     * @param state 授权流程状态随机值
     * @param code 第三方平台返回的授权码，取消或失败时可为空
     * @param error 第三方平台返回的错误标记，可为空
     * @param browser 当前浏览器 Cookie 中的随机标识
     * @return 发起端回调地址或携带票据的固定完成页地址
     */
    String callback(WebSession side, String source, String state, String code, String error, String browser);

    /**
     * 兑换第三方授权完成页返回的一次性结果票据
     * 校验浏览器标识与票据有效性，登录流程返回本站会话，绑定流程返回绑定结果
     *
     * @param side 发起授权的登录端标识
     * @param body 票据兑换请求参数
     * @param request 当前 HTTP 请求对象
     * @param browser 当前浏览器 Cookie 中的随机标识
     * @return 登录会话对象（LOGIN 场景）或第三方绑定视图（BIND 场景）
     */
    Object exchange(WebSession side, OAuthExchangeDTO body, HttpServletRequest request, String browser);

    /**
     * 第三方授权发起结果记录
     * 封装授权跳转视图与需写入响应 Cookie 的浏览器隔离标识，防止日志意外泄露敏感标识
     *
     * @param authorize 第三方授权跳转地址及有效期视图
     * @param browserId 用于关联浏览器流程的随机标识，仅写入 Cookie
     */
    record OAuthAuthorizeSession(OAuthAuthorizeVO authorize, String browserId) {

        /**
         * 返回脱敏后的类型名称，避免日志序列化输出浏览器标识
         *
         * @return 固定类型标识字符串
         */
        @Override
        public String toString() {
            return "OAuthAuthorizeSession";
        }
    }
}
