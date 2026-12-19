package com.xuan.store;

import com.xuan.client.MailClient;
import com.xuan.constant.AuthMessages;
import com.xuan.constant.ErrorCode;
import com.xuan.exception.BusinessException;
import com.xuan.properties.AuthProperties;
import com.xuan.utils.EmailTemplateUtils;
import com.xuan.utils.RedisScripts;
import com.xuan.utils.TokenUtils;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

import java.security.SecureRandom;
import java.time.Duration;
import java.util.List;
import java.util.Locale;

/**
 * 邮件验证码存储，独立保存五分钟，按用途和邮箱一次性校验，不返回答案。
 */
@Component
@RequiredArgsConstructor
public class EmailCodeStore {

    /** 注册验证码用途。 */
    public static final String REGISTER = "register";
    /** 博客登录验证码用途。 */
    public static final String LOGIN = "login";
    /** 后台登录验证码用途。 */
    public static final String ADMIN_LOGIN = "admin-login";
    /** 更换邮箱验证码用途。 */
    public static final String EMAIL_CHANGE = "email-change:";
    /** 生成随机凭据的安全随机源。 */
    private static final SecureRandom RANDOM = new SecureRandom();
    /** 原子校验或取出并删除一次性凭据的脚本。 */
    private static final DefaultRedisScript<String> CONSUME =
            RedisScripts.load("lua/ticket/email-code-consume.lua", String.class);
    private final StringRedisTemplate stringRedisTemplate;
    private final AuthProperties authProperties;
    private final MailClient mailClient;

    /**
     * 发送邮件验证码，先保存摘要，发送失败时删除本次验证码并抛出错误。
     *
     * @param email 邮箱地址
     * @param purpose 验证码用途
     */
    public void send(String email, String purpose) {
        // 1. 按邮箱和用途保存验证码摘要
        String code = String.format(Locale.ROOT, "%06d", RANDOM.nextInt(1_000_000));
        String key = key(email, purpose);
        stringRedisTemplate.opsForValue().set(key, TokenUtils.digest(code), Duration.ofMinutes(5));
        // 2. 选择对应的邮件内容并发送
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
            mailClient.send(email, "Drifting Leaves - " + action + "验证码",
                    "您正在" + action + "，验证码：" + code + "。五分钟内仅用于本次操作，请勿向他人透露。若非本人操作，请忽略。",
                    EmailTemplateUtils.verificationCode(action, code));
        } catch (RuntimeException exception) {
            // 3. 发送失败时撤销本次验证码
            stringRedisTemplate.delete(key);
            throw exception;
        }
    }

    /**
     * 校验邮件验证码，每次尝试后删除，拒绝错误、过期、重复或跨用途使用。
     *
     * @param email 邮箱地址
     * @param purpose 验证码用途
     * @param code 用户提交的验证码
     */
    public void verify(String email, String purpose, String code) {
        String expected = stringRedisTemplate.execute(CONSUME, List.of(key(email, purpose)));
        if (code == null || expected == null || !expected.equals(TokenUtils.digest(code))) {
            throw new BusinessException(HttpServletResponse.SC_BAD_REQUEST, ErrorCode.EMAIL_CODE_INVALID, AuthMessages.EMAIL_CODE_INVALID);
        }
    }

    /**
     * 清除旧邮箱验证码，邮箱已解绑时也不能保留已尝试使用的验证码。
     *
     * @param email 邮箱地址
     * @param purpose 验证码用途
     */
    public void discard(String email, String purpose) {
        stringRedisTemplate.delete(key(email, purpose));
    }

    /**
     * 生成邮件验证码缓存键，统一邮箱大小写并去掉首尾空白，不保存原邮箱地址。
     */
    private String key(String email, String purpose) {
        return authProperties.getRedisPrefix() + "email-code:" + purpose + ":"
                + TokenUtils.digest(email.strip().toLowerCase(Locale.ROOT));
    }
}
