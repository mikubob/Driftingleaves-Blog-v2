package com.xuan.service.impl;

import cn.hutool.captcha.CaptchaUtil;
import cn.hutool.captcha.CircleCaptcha;
import cn.hutool.captcha.generator.RandomGenerator;
import com.xuan.constant.ErrorCodeConstant;
import com.xuan.constant.MessageConstant;
import com.xuan.exception.BusinessException;
import com.xuan.properties.AuthProperties;
import com.xuan.service.EmailService;
import com.xuan.service.ICaptchaService;
import com.xuan.utils.EmailTemplateUtils;
import com.xuan.utils.RedisScriptUtils;
import com.xuan.utils.TokenUtils;
import com.xuan.vo.ArithmeticCaptchaVO;
import com.xuan.vo.CaptchaVO;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;

import java.security.SecureRandom;
import java.time.Duration;
import java.util.List;
import java.util.Locale;

/** 统一签发和核销验证码。图形与算术保存答案，邮件只保存摘要。 */
@Service
@RequiredArgsConstructor
public class CaptchaServiceImpl implements ICaptchaService {

    private static final SecureRandom RANDOM = new SecureRandom();

    /** 验证码有效期（秒）。 */
    private static final int EXPIRES_IN = 120;
    /** 隔离手机端图形验证码的用途标识。 */
    private static final String MOBILE_PURPOSE = "mobile-admin:";
    /** 原子校验或取出并删除一次性凭据的脚本。 */
    private static final DefaultRedisScript<String> CONSUME =
            RedisScriptUtils.load("lua/ticket/code-consume.lua", String.class);
    private final StringRedisTemplate stringRedisTemplate;
    private final AuthProperties authProperties;
    private final EmailService emailService;

    /** 生成登录图形验证码，验证码答案只保存在 Redis 中。 */
    @Override
    public CaptchaVO createCaptcha(boolean mobile) {
        // 从同一个验证码中取得图片和答案。
        CircleCaptcha captcha = CaptchaUtil.createCircleCaptcha(200, 80, new RandomGenerator("0123456789", 6), 20);
        String image = captcha.getImageBase64Data();
        String code = captcha.getCode();

        // 按手机端或网页端保存答案，响应只包含标识、图片和有效期。
        String captchaId = issue(code, mobile ? MOBILE_PURPOSE : "");
        return CaptchaVO.builder()
                .captchaId(captchaId)
                .imageBase64(image)
                .expiresIn(EXPIRES_IN)
                .build();
    }

    /** 生成一至九的加减乘算术验证码，减法不产生负数，答案只保存在 Redis 中。 */
    @Override
    public ArithmeticCaptchaVO createArithmeticCaptcha() {
        // 随机选择两个操作数和运算符。
        int left = RANDOM.nextInt(9) + 1;
        int right = RANDOM.nextInt(9) + 1;
        int operation = RANDOM.nextInt(3);

        // 1 减法先把较大的数放在左边，避免产生负数。
        if (operation == 1 && left < right) {
            int previous = left;
            left = right;
            right = previous;
        }

        String operator;
        int answer;
        if (operation == 0) {
            operator = "+";
            answer = left + right;
        } else if (operation == 1) {
            operator = "-";
            answer = left - right;
        } else {
            operator = "×";
            answer = left * right;
        }

        // 答案存入 Redis，客户端只收到题目、标识和有效期。
        String question = left + " " + operator + " " + right + " = ?";
        String captchaId = issue(Integer.toString(answer), "math:");
        return ArithmeticCaptchaVO.builder()
                .captchaId(captchaId)
                .question(question)
                .expiresIn(EXPIRES_IN)
                .build();
    }

    @Override
    public void verify(String captchaId, String code) {
        verify(captchaId, code, "");
    }

    @Override
    public void verifyMobile(String captchaId, String code) {
        verify(captchaId, code, MOBILE_PURPOSE);
    }

    @Override
    public void verifyArithmetic(String captchaId, String answer) {
        verify(captchaId, answer, "math:");
    }

    /** 按用途短期保存验证码答案。 */
    private String issue(String code, String purpose) {
        String captchaId = TokenUtils.random();
        stringRedisTemplate.opsForValue().set(captchaKey(captchaId, purpose), code, Duration.ofSeconds(EXPIRES_IN));
        return captchaId;
    }

    /** 一次性取出当前用途的答案，再比较用户输入。 */
    private void verify(String captchaId, String code, String purpose) {
        if (captchaId == null || !captchaId.matches("[A-Za-z0-9_-]{43}")) {
            throw invalid();
        }
        String expected = stringRedisTemplate.execute(CONSUME, List.of(captchaKey(captchaId, purpose)));
        if (expected == null || !expected.equals(code)) {
            throw invalid();
        }
    }

    /** 生成用途隔离的验证码缓存键。 */
    private String captchaKey(String captchaId, String purpose) {
        return authProperties.getRedisPrefix() + "captcha:" + purpose + TokenUtils.digest(captchaId);
    }

    /** 返回统一的验证码错误，不区分过期和答案错误。 */
    private BusinessException invalid() {
        return new BusinessException(HttpServletResponse.SC_BAD_REQUEST, "CAPTCHA_INVALID", MessageConstant.CAPTCHA_INVALID);
    }

    /** 发送邮件验证码，先保存摘要，发送失败时删除本次验证码并抛出错误。 */
    @Override
    public void sendEmail(String email, String purpose) {
        String code = String.format(Locale.ROOT, "%06d", RANDOM.nextInt(1_000_000));
        String key = emailKey(email, purpose);
        stringRedisTemplate.opsForValue().set(key, TokenUtils.digest(code), Duration.ofMinutes(5));
        // 选择对应的邮件内容并发送
        try {
            String action = switch (purpose) {
                case REGISTER -> "注册账号";
                case LOGIN -> "邮箱登录";
                case ADMIN_LOGIN -> "后台登录";
                default -> {
                    if (purpose.startsWith(EMAIL_CHANGE)) {
                        yield "更换账号邮箱";
                    }
                    throw new IllegalArgumentException("未知邮件验证码用途");
                }
            };
            emailService.send(email, "Drifting Leaves - " + action + "验证码",
                    "您正在" + action + "，验证码：" + code + "。五分钟内仅用于本次操作，请勿向他人透露。若非本人操作，请忽略。",
                    EmailTemplateUtils.verificationCode(action, code));
        } catch (RuntimeException exception) {
            // 发送失败时撤销本次验证码
            stringRedisTemplate.delete(key);
            throw exception;
        }
    }

    /** 校验邮件验证码，每次尝试后删除，拒绝错误、过期、重复或跨用途使用。 */
    @Override
    public void verifyEmail(String email, String purpose, String code) {
        String expected = stringRedisTemplate.execute(CONSUME, List.of(emailKey(email, purpose)));
        if (code == null || expected == null || !expected.equals(TokenUtils.digest(code))) {
            throw new BusinessException(HttpServletResponse.SC_BAD_REQUEST, ErrorCodeConstant.EMAIL_CODE_INVALID, MessageConstant.EMAIL_CODE_INVALID);
        }
    }

    /** 清除旧邮箱验证码，邮箱已解绑时也不能保留已尝试使用的验证码。 */
    @Override
    public void discardEmail(String email, String purpose) {
        stringRedisTemplate.delete(emailKey(email, purpose));
    }

    /** 生成邮件验证码缓存键，统一邮箱大小写并去掉首尾空白，不保存原邮箱地址。 */
    private String emailKey(String email, String purpose) {
        return authProperties.getRedisPrefix() + "email-code:" + purpose + ":"
                + TokenUtils.digest(email.strip().toLowerCase(Locale.ROOT));
    }
}
