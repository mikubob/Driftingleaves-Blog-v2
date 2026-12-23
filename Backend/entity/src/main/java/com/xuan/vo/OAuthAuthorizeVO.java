package com.xuan.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.ToString;

import java.io.Serial;
import java.io.Serializable;

/**
 * 第三方授权跳转视图对象 - 用于封装返回给前端的 OAuth 授权跳转数据
 * 包含第三方平台授权跳转地址及 state 剩余有效秒数，适用于发起第三方登录或账号绑定授权场景
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class OAuthAuthorizeVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 第三方平台授权跳转地址（含防重放参数，不参与 toString 输出）
     */
    @ToString.Exclude
    private String authorizationUrl;

    /**
     * 授权 state 过期时间（秒）
     */
    private int expiresIn;
}
