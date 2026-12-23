package com.xuan.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.ToString;

import java.io.Serial;
import java.io.Serializable;

/**
 * 后台创建用户请求参数对象 - 封装管理员新增用户时的基础资料与初始状态
 * 包含用户名、密码、昵称、邮箱、头像、个人简介及启用状态（默认启用），角色需通过单独的角色分配接口设置，适用于后台新增用户接口
 */
@Data
@NoArgsConstructor
public class AdminUserCreateDTO implements Serializable {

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
     * 用户昵称（长度 1-64 位）
     */
    @NotNull
    @Size(min = 1, max = 64)
    private String nickname;

    /**
     * 电子邮箱（可选，最长 254 位）
     */
    @Email
    @Size(max = 254)
    private String email;

    /**
     * 头像 URL（可选，最长 2048 位）
     */
    @Size(max = 2048)
    private String avatar;

    /**
     * 个人简介（可选，最长 500 位）
     */
    @Size(max = 500)
    private String intro;

    /**
     * 账号状态（0-禁用 1-启用，默认 1）
     */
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
}
