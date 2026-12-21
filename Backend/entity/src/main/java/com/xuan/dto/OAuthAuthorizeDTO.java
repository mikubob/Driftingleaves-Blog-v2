package com.xuan.dto;

import com.xuan.enumeration.OAuthOperation;
import jakarta.validation.constraints.NotNull;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;

/**
 * 操作只能选枚举里的值，要绑定谁从原本站会话里取。
 */
@Data
@NoArgsConstructor
public class OAuthAuthorizeDTO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    // 第三方授权操作类型
    @NotNull
    private OAuthOperation operation;
}
