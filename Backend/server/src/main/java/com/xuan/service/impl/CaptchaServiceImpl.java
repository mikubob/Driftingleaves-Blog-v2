package com.xuan.service.impl;

import cn.hutool.captcha.CircleCaptcha;
import com.xuan.service.ICaptchaService;
import com.xuan.store.CaptchaStore;
import com.xuan.utils.CaptchaUtils;
import com.xuan.vo.ArithmeticCaptchaVO;
import com.xuan.vo.CaptchaVO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.security.SecureRandom;

/**
 * 生成图形和算术验证码，将答案保存在 Redis 中。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CaptchaServiceImpl implements ICaptchaService {

    private static final SecureRandom RANDOM = new SecureRandom();

    private final CaptchaStore captchaStore;

    /**
     * 生成登录图形验证码，验证码答案只保存在 Redis 中。
     *
     * @param mobile 是否为手机端生成验证码
     * @return 图形验证码结果
     */
    @Override
    public CaptchaVO createCaptcha(boolean mobile) {
        // 1. 从同一个验证码中取得图片和答案。
        CircleCaptcha captcha = CaptchaUtils.create();
        String image = captcha.getImageBase64Data();
        String code = captcha.getCode();

        // 2. 按手机端或网页端保存答案，响应只包含标识、图片和有效期。
        String captchaId = mobile ? captchaStore.issueMobile(code) : captchaStore.issue(code);
        return CaptchaVO.builder()
                .captchaId(captchaId)
                .imageBase64(image)
                .expiresIn(CaptchaStore.EXPIRES_IN)
                .build();
    }

    /**
     * 生成一至九的加减乘算术验证码，减法不产生负数，答案只保存在 Redis 中。
     *
     * @return 算术验证码结果
     */
    @Override
    public ArithmeticCaptchaVO createArithmeticCaptcha() {
        // 1. 随机选择两个操作数和运算符。
        int left = RANDOM.nextInt(9) + 1;
        int right = RANDOM.nextInt(9) + 1;
        int operation = RANDOM.nextInt(3);

        // 1.1 减法先把较大的数放在左边，避免产生负数。
        if (operation == 1 && left < right) {
            int previous = left;
            left = right;
            right = previous;
        }

        // 2. 按选定的运算符计算答案。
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

        // 3. 答案存入 Redis，客户端只收到题目、标识和有效期。
        String question = left + " " + operator + " " + right + " = ?";
        String captchaId = captchaStore.issueArithmetic(answer);
        return ArithmeticCaptchaVO.builder()
                .captchaId(captchaId)
                .question(question)
                .expiresIn(CaptchaStore.EXPIRES_IN)
                .build();
    }
}
