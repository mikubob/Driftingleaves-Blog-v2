package com.xuan.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.ToString;

import java.io.Serial;
import java.io.Serializable;

/**
 * 第三方授权票据兑换请求参数对象 - 用于兑换 OAuth 回调生成的结果票据
 * 包含一次性结果票据，仅允许兑换一次，不能直接作为本站登录令牌使用
 */
@Data
@NoArgsConstructor
public class OAuthExchangeDTO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 一次性授权结果票据，固定 43 位 URL 安全字符
     */
    @NotNull
    @Pattern(regexp = "[A-Za-z0-9_-]{43}", message = "{validation.verificationTicket}")
    @ToString.Exclude
    private String ticket;
}
