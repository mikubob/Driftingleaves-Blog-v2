package com.xuan.service;

import com.xuan.vo.ArithmeticCaptchaVO;
import com.xuan.vo.CaptchaVO;

/**
 * 验证码服务接口 - 定义图形、算术及邮件验证码签发与核销管理相关的业务操作方法
 * 涵盖按端和业务用途隔离的验证码生成、一次性原子核验、邮件发送及失效清理能力
 */
public interface ICaptchaService {

    /**
     * 注册场景邮件验证码用途标识
     */
    String REGISTER = "register";
    /**
     * 博客端登录场景邮件验证码用途标识
     */
    String LOGIN = "login";
    /**
     * 后台登录场景邮件验证码用途标识
     */
    String ADMIN_LOGIN = "admin-login";
    /**
     * 更换绑定邮箱场景邮件验证码用途前缀
     */
    String EMAIL_CHANGE = "email-change:";

    /**
     * 生成登录用图形验证码
     * 按网页端与手机端隔离存储答案至 Redis，客户端仅返回标识、Base64 图片及有效期
     *
     * @param mobile 是否为手机后台端生成隔离图形验证码
     * @return 验证码标识、图片内容及有效期视图
     */
    CaptchaVO createCaptcha(boolean mobile);

    /**
     * 生成评论与留言场景使用的算术验证码
     * 随机生成非负加减乘题目并将计算结果存入 Redis，防止自动化提交滥用
     *
     * @return 验证码标识、算术题目及有效期视图
     */
    ArithmeticCaptchaVO createArithmeticCaptcha();

    /**
     * 校验网页端图形验证码
     * 无论校验是否通过均立即作废该验证码，防止重复暴力尝试
     *
     * @param captchaId 图形验证码唯一标识
     * @param code 用户提交的验证码文本
     */
    void verify(String captchaId, String code);

    /**
     * 校验手机后台端独立的图形验证码
     * 仅核对手机端隔离命名空间下的验证码答案，尝试后立即失效
     *
     * @param captchaId 手机端图形验证码唯一标识
     * @param code 用户提交的验证码文本
     */
    void verifyMobile(String captchaId, String code);

    /**
     * 校验评论或留言提交的算术验证码答案
     * 核对算术专用命名空间中的答案，验证尝试后立即作废
     *
     * @param captchaId 算术验证码唯一标识
     * @param answer 用户提交的算术答案
     */
    void verifyArithmetic(String captchaId, String answer);

    /**
     * 生成并发送指定用途的邮件验证码
     * 在缓存中仅保存验证码摘要，若邮件投递失败则立即撤销已生成的缓存记录
     *
     * @param email 目标收件邮箱地址
     * @param purpose 验证码业务用途标识
     */
    void sendEmail(String email, String purpose);

    /**
     * 一次性校验指定邮箱与用途的邮件验证码
     * 通过原子脚本比对摘要并立即消费，确保验证码不可跨用途或重复使用
     *
     * @param email 目标邮箱地址
     * @param purpose 验证码业务用途标识
     * @param code 用户提交的邮件验证码
     */
    void verifyEmail(String email, String purpose, String code);

    /**
     * 主动废弃指定邮箱与用途对应的旧邮件验证码
     * 常用于邮箱变更或解绑等场景，避免历史未过期验证码被继续利用
     *
     * @param email 目标邮箱地址
     * @param purpose 验证码业务用途标识
     */
    void discardEmail(String email, String purpose);
}
