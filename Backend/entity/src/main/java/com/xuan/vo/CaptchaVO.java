package com.xuan.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;

/**
 * 图形验证码视图对象 - 用于封装返回给前端的图形验证码数据
 * 包含验证码随机标识、PNG Data URI 格式的 Base64 图片及过期时间，答案不出现在响应中，适用于登录与防刷校验场景。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CaptchaVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 验证码随机标识 ID
     */
    private String captchaId;

    /**
     * 验证码图片 Base64（PNG Data URI 格式）
     */
    private String imageBase64;

    /**
     * 过期时间（秒）
     */
    private int expiresIn;
}
