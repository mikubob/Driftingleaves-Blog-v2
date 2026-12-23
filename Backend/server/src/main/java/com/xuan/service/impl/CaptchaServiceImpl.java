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

/**
 * 验证码服务实现类
 * 按用途签发和核销验证码，使用 Redis 脚本确保同一验证码只能成功消费一次。
 */
@Service
@RequiredArgsConstructor
public class CaptchaServiceImpl implements ICaptchaService {

    /**
     * 加密安全的随机数生成器，用于生成算术题与六位数字邮件验证码
     */
    private static final SecureRandom RANDOM = new SecureRandom();

    /**
     * 图形与算术验证码有效期（秒）
     */
    private static final int EXPIRES_IN = 120;

    /**
     * 隔离手机管理端图形验证码的用途前缀
     */
    private static final String MOBILE_PURPOSE = "mobile-admin:";

    /**
     * 原子取出并删除一次性验证码凭据的 Lua 脚本，防止并发重放校验
     */
    private static final DefaultRedisScript<String> CONSUME =
            RedisScriptUtils.load("lua/ticket/code-consume.lua", String.class);

    /**
     * Redis 字符串模板，用于保存与消费验证码凭据
     */
    private final StringRedisTemplate stringRedisTemplate;

    /**
     * 认证配置属性，提供统一的 Redis 键前缀
     */
    private final AuthProperties authProperties;

    /**
     * 邮件发送服务，用于投递邮箱验证码
     */
    private final EmailService emailService;

    /**
     * 生成登录图形验证码
     * 答案仅保存在 Redis 中并按网页端与手机端隔离用途，客户端只收到标识、图片与有效期
     *
     * @param mobile 是否为手机管理端图形验证码
     * @return 图形验证码视图
     */
    @Override
    public CaptchaVO createCaptcha(boolean mobile) {
        // 1. 生成六位数字干扰圆圈图形验证码，提取 Base64 图片与答案
        CircleCaptcha captcha = CaptchaUtil.createCircleCaptcha(200, 80, new RandomGenerator("0123456789", 6), 20);
        String image = captcha.getImageBase64Data();
        String code = captcha.getCode();

        // 2. 按所属端隔离用途写入 Redis，组装响应对象（不返回答案）
        String captchaId = issue(code, mobile ? MOBILE_PURPOSE : "");
        return CaptchaVO.builder()
                .captchaId(captchaId)
                .imageBase64(image)
                .expiresIn(EXPIRES_IN)
                .build();
    }

    /**
     * 生成加减乘算术验证码
     * 操作数范围为 1 至 9，减法自动调整顺序避免负数结果，答案仅保存在 Redis 中
     *
     * @return 算术验证码视图
     */
    @Override
    public ArithmeticCaptchaVO createArithmeticCaptcha() {
        // 1. 随机生成两个 1~9 的操作数与运算符类型（0: 加, 1: 减, 2: 乘）
        int left = RANDOM.nextInt(9) + 1;
        int right = RANDOM.nextInt(9) + 1;
        int operation = RANDOM.nextInt(3);

        // 2. 减法运算时将较大数置于左侧，避免出现负数答案
        if (operation == 1 && left < right) {
            int previous = left;
            left = right;
            right = previous;
        }

        // 3. 计算算术结果并拼装展示题目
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

        // 4. 将答案存入 Redis 算术用途命名空间，仅向客户端返回题目、标识和有效期
        String question = left + " " + operator + " " + right + " = ?";
        String captchaId = issue(Integer.toString(answer), "math:");
        return ArithmeticCaptchaVO.builder()
                .captchaId(captchaId)
                .question(question)
                .expiresIn(EXPIRES_IN)
                .build();
    }

    /**
     * 校验网页端图形验证码
     *
     * @param captchaId 验证码标识
     * @param code      用户输入的验证码
     */
    @Override
    public void verify(String captchaId, String code) {
        verify(captchaId, code, "");
    }

    /**
     * 校验手机管理端图形验证码
     *
     * @param captchaId 验证码标识
     * @param code      用户输入的验证码
     */
    @Override
    public void verifyMobile(String captchaId, String code) {
        verify(captchaId, code, MOBILE_PURPOSE);
    }

    /**
     * 校验算术验证码
     *
     * @param captchaId 验证码标识
     * @param answer    用户输入的计算答案
     */
    @Override
    public void verifyArithmetic(String captchaId, String answer) {
        verify(captchaId, answer, "math:");
    }

    /**
     * 生成随机验证码标识并按用途短期保存答案至 Redis
     *
     * @param code    验证码正确答案
     * @param purpose 用途隔离前缀
     * @return 生成的验证码标识
     */
    private String issue(String code, String purpose) {
        String captchaId = TokenUtils.random();
        stringRedisTemplate.opsForValue().set(captchaKey(captchaId, purpose), code, Duration.ofSeconds(EXPIRES_IN));
        return captchaId;
    }

    /**
     * 按用途原子核销验证码并比对用户输入
     * 无论成功与否均在取出时同步删除缓存键，防止暴力猜测与重放攻击
     *
     * @param captchaId 验证码标识
     * @param code      用户输入内容
     * @param purpose   用途隔离前缀
     */
    private void verify(String captchaId, String code, String purpose) {
        // 1. 校验验证码标识格式是否合法，提前拦截畸形输入
        if (captchaId == null || !captchaId.matches("[A-Za-z0-9_-]{43}")) {
            throw invalid();
        }

        // 2. 通过 Lua 脚本原子读取并删除答案，核对用户提交值是否一致
        String expected = stringRedisTemplate.execute(CONSUME, List.of(captchaKey(captchaId, purpose)));
        if (expected == null || !expected.equals(code)) {
            throw invalid();
        }
    }

    /**
     * 构造按用途隔离的图形/算术验证码 Redis 键，对标识做摘要避免明文落键
     *
     * @param captchaId 验证码标识
     * @param purpose   用途隔离前缀
     * @return 完整 Redis 键名
     */
    private String captchaKey(String captchaId, String purpose) {
        return authProperties.getRedisPrefix() + "captcha:" + purpose + TokenUtils.digest(captchaId);
    }

    /**
     * 构造统一的验证码无效异常，不区分过期与填写错误
     *
     * @return 400 验证码无效业务异常
     */
    private BusinessException invalid() {
        return new BusinessException(HttpServletResponse.SC_BAD_REQUEST, "CAPTCHA_INVALID", MessageConstant.CAPTCHA_INVALID);
    }

    /**
     * 生成并发送六位数字邮件验证码
     * 先在 Redis 保存验证码摘要（有效期 5 分钟），若邮件投递失败则立即删除刚写入的凭据再抛出异常
     *
     * @param email   目标邮箱地址
     * @param purpose 验证码业务用途标识
     */
    @Override
    public void sendEmail(String email, String purpose) {
        // 1. 生成六位随机数字验证码，仅将摘要按用途写入 Redis
        String code = String.format(Locale.ROOT, "%06d", RANDOM.nextInt(1_000_000));
        String key = emailKey(email, purpose);
        stringRedisTemplate.opsForValue().set(key, TokenUtils.digest(code), Duration.ofMinutes(5));

        // 2. 按业务用途匹配邮件主题与模板内容并发送；投递失败时撤销本次验证码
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
            // 发送失败时清理已写入的验证码，避免残留无效凭据
            stringRedisTemplate.delete(key);
            throw exception;
        }
    }

    /**
     * 核销邮件验证码
     * 每次尝试均原子删除缓存记录，拒绝错误、过期、重复使用或跨用途复用
     *
     * @param email   邮箱地址
     * @param purpose 验证码业务用途标识
     * @param code    用户提交的验证码
     */
    @Override
    public void verifyEmail(String email, String purpose, String code) {
        String expected = stringRedisTemplate.execute(CONSUME, List.of(emailKey(email, purpose)));
        if (code == null || expected == null || !expected.equals(TokenUtils.digest(code))) {
            throw new BusinessException(HttpServletResponse.SC_BAD_REQUEST, ErrorCodeConstant.EMAIL_CODE_INVALID, MessageConstant.EMAIL_CODE_INVALID);
        }
    }

    /**
     * 主动废弃指定邮箱与用途对应的待校验验证码
     * 用于邮箱更换或解绑等场景，确保旧验证码无法继续使用
     *
     * @param email   邮箱地址
     * @param purpose 验证码业务用途标识
     */
    @Override
    public void discardEmail(String email, String purpose) {
        stringRedisTemplate.delete(emailKey(email, purpose));
    }

    /**
     * 构造邮件验证码 Redis 键
     * 先规范化邮箱（去首尾空白并转小写）再取摘要，不把明文邮箱写入键名
     *
     * @param email   邮箱地址
     * @param purpose 验证码业务用途标识
     * @return 完整 Redis 键名
     */
    private String emailKey(String email, String purpose) {
        return authProperties.getRedisPrefix() + "email-code:" + purpose + ":"
                + TokenUtils.digest(email.strip().toLowerCase(Locale.ROOT));
    }
}
