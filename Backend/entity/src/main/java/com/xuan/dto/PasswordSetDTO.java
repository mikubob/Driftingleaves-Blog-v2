package com.xuan.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.AccessLevel;
import lombok.Data;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.ToString;

import java.io.Serial;
import java.io.Serializable;

/**
 * 密码设置与修改请求参数对象 - 用于设置初始密码或修改当前登录密码
 * 包含新密码与可选的当前密码；账号已有密码时必须提供并校验旧密码，原无密码时不得传入当前密码字段
 */
@Data
@NoArgsConstructor
public class PasswordSetDTO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 新密码，长度 8-64 个字符
     */
    @NotNull
    @Size(min = 8, max = 64, message = "{validation.password}")
    @ToString.Exclude
    private String newPassword;

    /**
     * 当前密码，长度 8-64 个字符，仅在账号已设置密码时传入
     */
    @Size(min = 8, max = 64, message = "{validation.password}")
    @ToString.Exclude
    private String currentPassword;

    /**
     * 标记请求中是否显式传入了当前密码字段
     */
    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    private boolean currentPasswordPresent;

    /**
     * 设置当前密码，保留原始空白。
     *
     * @param value 请求传入的当前密码
     */
    public void setCurrentPassword(String value) {
        currentPasswordPresent = true;
        currentPassword = value;
    }

    /**
     * 判断请求中是否包含该字段。
     *
     * @return 是否显式提交了当前密码
     */
    public boolean hasCurrentPassword() {
        return currentPasswordPresent;
    }
}
