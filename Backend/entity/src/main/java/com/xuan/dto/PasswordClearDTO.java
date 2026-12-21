package com.xuan.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.ToString;

import java.io.Serial;
import java.io.Serializable;

/**
 * 清除密码时要提供当前密码，用户身份从会话取，不能传目标用户 ID。
 */
@Data
@NoArgsConstructor
public class PasswordClearDTO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    // 当前密码
    @NotNull
    @Size(min = 8, max = 64, message = "{validation.password}")
    @ToString.Exclude
    private String currentPassword;
}
