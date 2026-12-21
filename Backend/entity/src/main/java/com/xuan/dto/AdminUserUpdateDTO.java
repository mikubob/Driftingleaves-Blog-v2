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
 * 修改资料要填全，可空字段也不能漏；用户名、密码和角色不在这里修改。
 */
@Data
@NoArgsConstructor
public class AdminUserUpdateDTO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    // 昵称
    @NotNull
    @Size(min = 1, max = 64)
    private String nickname;

    // 电子邮箱
    @Email
    @Size(max = 254)
    private String email;

    // 新邮箱验证码
    @Pattern(regexp = "[0-9]{6}", message = "{validation.newEmailCode}")
    @ToString.Exclude
    private String emailCode;

    // 头像URL
    @Size(max = 2048)
    private String avatar;

    // 个人简介
    @Size(max = 500)
    private String intro;

    // 是否传入邮箱
    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    private boolean emailPresent;

    // 是否传入头像
    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    private boolean avatarPresent;

    // 是否传入个人简介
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
