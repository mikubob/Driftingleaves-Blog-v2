package com.xuan.dto;

import com.xuan.enumeration.OAuthOperation;
import jakarta.validation.constraints.NotNull;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;

/**
 * 第三方授权发起请求参数对象 - 用于指定 OAuth 授权流程的操作类型
 * 仅接收枚举定义的操作类型，绑定账号时的目标用户由服务端原有登录会话确定
 */
@Data
@NoArgsConstructor
public class OAuthAuthorizeDTO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 第三方授权操作类型（登录或绑定等枚举值）
     */
    @NotNull
    private OAuthOperation operation;
}
