package com.xuan.dto;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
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
 * 后台更新用户资料请求参数对象 - 封装全量替换用户资料所需的参数
 * 包含昵称、邮箱、新邮箱验证码、头像与个人简介，修改资料须完整提交可空字段；用户名、密码和角色不在此接口修改，适用于后台编辑用户资料接口
 */
@Data
@NoArgsConstructor
public class AdminUserUpdateDTO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 用户昵称（长度 1-64 位）
     */
    @NotNull
    @Size(min = 1, max = 64)
    private String nickname;

    /**
     * 电子邮箱（可传空清空，最长 254 位）
     */
    @Email
    @Size(max = 254)
    private String email;

    /**
     * 新邮箱验证码（6 位数字，换绑邮箱时校验）
     */
    @Pattern(regexp = "[0-9]{6}", message = "{validation.newEmailCode}")
    @ToString.Exclude
    private String emailCode;

    /**
     * 头像 URL（可传空清空，最长 2048 位）
     */
    @Size(max = 2048)
    private String avatar;

    /**
     * 个人简介（可传空清空，最长 500 位）
     */
    @Size(max = 500)
    private String intro;

    /**
     * 标记请求中是否显式传入邮箱字段
     */
    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    private boolean emailPresent;

    /**
     * 标记请求中是否显式传入头像字段
     */
    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    private boolean avatarPresent;

    /**
     * 标记请求中是否显式传入个人简介字段
     */
    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    private boolean introPresent;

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
        emailPresent = true;
        email = value == null || value.strip().isEmpty() ? null : value.strip();
    }

    /**
     * 设置头像地址，空白内容按 null 处理。
     *
     * @param value 请求传入的头像地址
     */
    public void setAvatar(String value) {
        avatarPresent = true;
        avatar = value == null || value.strip().isEmpty() ? null : value.strip();
    }

    /**
     * 设置个人简介，空白内容按 null 处理。
     *
     * @param value 请求传入的个人简介
     */
    public void setIntro(String value) {
        introPresent = true;
        intro = value == null || value.strip().isEmpty() ? null : value.strip();
    }

    /**
     * 检查邮箱、头像和简介是否都已提交。
     *
     * @return 完整替换时必须显式提供的字段是否齐全
     */
    @AssertTrue(message = "{validation.userDetailsReopen}")
    public boolean isCompleteReplace() {
        return emailPresent && avatarPresent && introPresent;
    }
}
