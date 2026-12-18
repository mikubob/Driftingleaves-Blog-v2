package com.xuan.controller.auth;

import com.xuan.annotation.RateLimit;
import com.xuan.constant.RateLimitDefaults;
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
 * 验证码接口
 */
@Slf4j
@RestController
@RequiredArgsConstructor
public class CaptchaController {

    private final ICaptchaService captchaService;

    /**
     * 获取登录图形验证码
     *
     * @param request 当前 HTTP 请求
     * @return 图形验证码结果
     */
    @GetMapping({"/admin/auth/captcha", "/blog/auth/captcha", "/mobile-admin/auth/captcha"})
    @RateLimit(value = RateLimitDefaults.CAPTCHA, limit = RateLimitDefaults.CAPTCHA_LIMIT)
    public ResponseEntity<Result<CaptchaVO>> create(HttpServletRequest request) {
        log.info("生成登录图形验证码");
        boolean mobile = "/mobile-admin/auth/captcha".equals(request.getServletPath());
        CaptchaVO captcha = captchaService.createCaptcha(mobile);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(Result.ok(captcha));
    }

    /**
     * 获取评论和留言算术验证码
     *
     * @return 算术验证码结果
     */
    @GetMapping("/blog/auth/math-captcha")
    @RateLimit(value = RateLimitDefaults.CAPTCHA, limit = RateLimitDefaults.CAPTCHA_LIMIT)
    public ResponseEntity<Result<ArithmeticCaptchaVO>> arithmetic() {
        log.info("生成算术验证码");
        ArithmeticCaptchaVO captcha = captchaService.createArithmeticCaptcha();
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(Result.ok(captcha));
    }
}
