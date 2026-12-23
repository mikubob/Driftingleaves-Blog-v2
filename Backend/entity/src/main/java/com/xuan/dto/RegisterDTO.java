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
 * 用户注册请求参数对象 - 用于公开注册接口提交新账号资料
 * 继承邮箱地址校验，补充用户名、登录密码、用户昵称与邮箱验证码；新用户的角色和启用状态由服务端统一决定
 */
@Data
@NoArgsConstructor
@EqualsAndHashCode(callSuper = true)
@ToString(callSuper = true)
public class RegisterDTO extends EmailAddressDTO {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 登录用户名，3-64 位字母、数字或下划线
     */
    @NotNull
    @Pattern(regexp = "[A-Za-z0-9_]{3,64}", message = "{validation.username}")
    private String username;

    /**
     * 登录密码，长度 8-64 个字符
     */
    @NotNull
    @Size(min = 8, max = 64, message = "{validation.password}")
    @ToString.Exclude
    private String password;

    /**
     * 用户昵称，长度 1-64 个字符
     */
    @NotNull
    @Size(min = 1, max = 64)
    private String nickname;

    /**
     * 6 位数字邮箱验证码
     */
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
