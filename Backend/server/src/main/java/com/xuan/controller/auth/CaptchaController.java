package com.xuan.controller.auth;

import com.xuan.annotation.RateLimit;
import com.xuan.constant.RateLimitConstant;
import com.xuan.result.Result;
import com.xuan.service.ICaptchaService;
import com.xuan.vo.ArithmeticCaptchaVO;
import com.xuan.vo.CaptchaVO;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 验证码前端控制器 - 提供图形验证码与算术验证码相关的 REST API 接口
 * 面向管理后台、博客前台与手机后台，提供登录图形验证码及博客互动算术验证码的生成能力
 */
@Slf4j
@RestController
@RequiredArgsConstructor
public class CaptchaController {

    private final ICaptchaService captchaService;

    /**
     * 获取登录图形验证码
     * 此接口用于为管理后台、博客前台和手机后台生成一次性登录图形验证码，并设置禁止缓存响应头
     *
     * @param request 当前 HTTP 请求对象，用于根据路径判断是否为手机端验证码请求
     * @return 包含图形验证码标识与图片数据 {@link CaptchaVO} 且禁止缓存的响应结果
     */
    @GetMapping({"/admin/auth/captcha", "/blog/auth/captcha", "/mobile-admin/auth/captcha"})
    @RateLimit(value = RateLimitConstant.CAPTCHA, limit = RateLimitConstant.CAPTCHA_LIMIT)
    public ResponseEntity<Result<CaptchaVO>> create(HttpServletRequest request) {
        log.info("生成登录图形验证码");
        // 1. 根据请求路径判断是否为手机端并生成图形验证码
        boolean mobile = "/mobile-admin/auth/captcha".equals(request.getServletPath());
        CaptchaVO captcha = captchaService.createCaptcha(mobile);
        // 2. 返回验证码数据并禁止响应缓存
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(Result.ok(captcha));
    }

    /**
     * 获取评论和留言算术验证码
     * 此接口用于为博客前台发表评论与留言提供人机校验算术验证码，并设置禁止缓存响应头
     *
     * @return 包含算术题与校验标识 {@link ArithmeticCaptchaVO} 且禁止缓存的响应结果
     */
    @GetMapping("/blog/auth/math-captcha")
    @RateLimit(value = RateLimitConstant.CAPTCHA, limit = RateLimitConstant.CAPTCHA_LIMIT)
    public ResponseEntity<Result<ArithmeticCaptchaVO>> arithmetic() {
        log.info("生成算术验证码");
        // 1. 生成算术验证码
        ArithmeticCaptchaVO captcha = captchaService.createArithmeticCaptcha();
        // 2. 返回验证码数据并禁止响应缓存
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(Result.ok(captcha));
    }
}
