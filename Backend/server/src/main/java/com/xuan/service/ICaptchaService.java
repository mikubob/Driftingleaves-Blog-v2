package com.xuan.service;

import com.xuan.vo.ArithmeticCaptchaVO;
import com.xuan.vo.CaptchaVO;

/**
 * 图形、算术和邮件验证码，按端和用途隔离。
 */
public interface ICaptchaService {

    /** 注册验证码用途。 */
    String REGISTER = "register";
    /** 博客登录验证码用途。 */
    String LOGIN = "login";
    /** 后台登录验证码用途。 */
    String ADMIN_LOGIN = "admin-login";
    /** 更换邮箱验证码用途。 */
    String EMAIL_CHANGE = "email-change:";

    /**
     * 生成登录图形验证码。
     *
     * @param mobile 是否为手机端生成验证码
     * @return 验证码标识、图片内容及有效期
     */
    CaptchaVO createCaptcha(boolean mobile);

    /**
     * 生成评论和留言算术验证码。
     *
     * @return 验证码标识、算术题目及有效期
     */
    ArithmeticCaptchaVO createArithmeticCaptcha();

    /** 校验网页图形验证码，尝试后立即作废。 */
    void verify(String captchaId, String code);

    /** 校验手机后台独立的图形验证码。 */
    void verifyMobile(String captchaId, String code);

    /** 校验评论或留言的算术题答案。 */
    void verifyArithmetic(String captchaId, String answer);

    /** 发送邮件验证码，投递失败时撤销。 */
    void sendEmail(String email, String purpose);

    /** 按邮箱和用途一次性校验。 */
    void verifyEmail(String email, String purpose, String code);

    /** 邮箱解绑时丢弃旧验证码。 */
    void discardEmail(String email, String purpose);
}
