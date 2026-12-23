package com.xuan.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.ToString;

import java.io.Serial;
import java.io.Serializable;

/**
 * 账号密码登录请求参数对象 - 封装用户名与密码登录凭证
 * 仅接收用户名和密码登录，不支持以邮箱作为登录名，适用于用户名密码登录接口
 */
@Data
@NoArgsConstructor
public class LoginDTO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 用户名（3-64 位字母、数字或下划线）
     */
    @NotNull
    @Pattern(regexp = "[A-Za-z0-9_]{3,64}", message = "{validation.username}")
    private String username;

    /**
     * 登录密码（长度 8-64 位）
     */
    @NotNull
    @Size(min = 8, max = 64, message = "{validation.password}")
    @ToString.Exclude
    private String password;

    /**
     * 设置用户名，去掉首尾空白。
     *
     * @param username 请求传入的用户名
     */
    public void setUsername(String username) {
        this.username = username == null ? null : username.strip();
    }
}
