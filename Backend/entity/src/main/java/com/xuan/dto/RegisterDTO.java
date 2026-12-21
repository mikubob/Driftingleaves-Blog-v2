package com.xuan.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.ToString;

import java.io.Serial;

/**
 * 公开注册只收这些字段，角色和启用状态由服务端决定。
 */
@Data
@NoArgsConstructor
@EqualsAndHashCode(callSuper = true)
@ToString(callSuper = true)
public class RegisterDTO extends EmailAddressDTO {

    @Serial
    private static final long serialVersionUID = 1L;

    // 用户名
    @NotNull
    @Pattern(regexp = "[A-Za-z0-9_]{3,64}", message = "{validation.username}")
    private String username;

    // 密码
    @NotNull
    @Size(min = 8, max = 64, message = "{validation.password}")
    @ToString.Exclude
    private String password;

    // 昵称
    @NotNull
    @Size(min = 1, max = 64)
    private String nickname;

    // 邮箱验证码
    @NotNull
    @Pattern(regexp = "[0-9]{6}", message = "{validation.emailCode}")
    @ToString.Exclude
    private String emailCode;

    /**
     * 设置用户名，去掉首尾空白。
     *
     * @param username 请求传入的用户名
     */
    public void setUsername(String username) {
        this.username = username == null ? null : username.strip();
    }

    /**
     * 设置昵称，去掉首尾空白。
     *
     * @param nickname 请求传入的昵称
     */
    public void setNickname(String nickname) {
        this.nickname = nickname == null ? null : nickname.strip();
    }
}
