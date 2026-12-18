package com.xuan.dto;

import com.xuan.validation.Password;
import com.xuan.validation.TextLength;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;

/**
 * 后台创建用户只收这些字段，默认启用，角色要走单独的分配接口。
 */
@Data
@NoArgsConstructor
public class AdminUserCreateDTO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    // 用户名
    @NotNull
    @Pattern(regexp = "[A-Za-z0-9_]{3,64}", message = "{validation.username}")
    private String username;

    // 密码
    @NotNull
    @Password
    private String password;

    // 昵称
    @NotNull
    @TextLength(min = 1, max = 64)
    private String nickname;

    // 电子邮箱
    @Email
    @TextLength(max = 254)
    private String email;

    // 头像URL
    @TextLength(max = 2048)
    private String avatar;

    // 个人简介
    @TextLength(max = 500)
    private String intro;

    // 状态
    @NotNull
    @Min(0)
    @Max(1)
    private Integer status = 1;

    /**
     * 设置用户名，去掉首尾空白。
     *
     * @param value 请求传入的用户名
     */
    public void setUsername(String value) {
        username = value == null ? null : value.strip();
    }

    /**
     * 设置昵称，去掉首尾空白。
     *
     * @param value 请求传入的昵称
     */
    public void setNickname(String value) {
        nickname = value == null ? null : value.strip();
    }

    /**
     * 设置邮箱地址，空白内容按 null 处理。
     *
     * @param value 请求传入的邮箱地址
     */
    public void setEmail(String value) {
        email = value == null || value.strip().isEmpty() ? null : value.strip();
    }

    /**
     * 设置头像地址，空白内容按 null 处理。
     *
     * @param value 请求传入的头像地址
     */
    public void setAvatar(String value) {
        avatar = value == null || value.strip().isEmpty() ? null : value.strip();
    }

    /**
     * 设置个人简介，空白内容按 null 处理。
     *
     * @param value 请求传入的个人简介
     */
    public void setIntro(String value) {
        intro = value == null || value.strip().isEmpty() ? null : value.strip();
    }

    /**
     * 设置启用状态。
     *
     * @param value 请求传入的启用状态
     */
    public void setStatus(Integer value) {
        status = value;
    }
}
