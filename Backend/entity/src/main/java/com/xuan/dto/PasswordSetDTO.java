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
 * 已有密码时要验证旧密码；原来没密码时不能传这个字段。
 */
@Data
@NoArgsConstructor
public class PasswordSetDTO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    // 新密码
    @NotNull
    @Size(min = 8, max = 64, message = "{validation.password}")
    @ToString.Exclude
    private String newPassword;

    // 当前密码
    @Size(min = 8, max = 64, message = "{validation.password}")
    @ToString.Exclude
    private String currentPassword;

    // 是否传入当前密码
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
