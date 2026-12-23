package com.xuan.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;

/**
 * 算术验证码视图对象 - 用于封装返回给前端的算术验证码题目与随机标识数据
 * 包含验证码随机标识、算术题目及有效期，答案仅保存在服务端，适用于登录、注册及表单防刷校验场景。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ArithmeticCaptchaVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 验证码随机标识 ID
     */
    private String captchaId;

    /**
     * 算术验证码题目
     */
    private String question;

    /**
     * 过期时间（秒）
     */
    private int expiresIn;
}
