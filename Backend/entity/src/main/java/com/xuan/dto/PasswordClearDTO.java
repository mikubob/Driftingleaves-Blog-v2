package com.xuan.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.ToString;

import java.io.Serial;
import java.io.Serializable;

/**
 * 密码清除请求参数对象 - 用于当前用户清除本地登录密码
 * 包含待校验的当前密码，目标用户身份由服务端登录会话确定，不接受传入目标用户 ID
 */
@Data
@NoArgsConstructor
public class PasswordClearDTO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 当前登录密码，长度 8-64 个字符
     */
    @NotNull
    @Size(min = 8, max = 64, message = "{validation.password}")
    @ToString.Exclude
    private String currentPassword;
}
