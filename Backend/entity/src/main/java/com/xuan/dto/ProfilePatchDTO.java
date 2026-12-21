package com.xuan.dto;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Email;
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
 * setter 记下字段有没有出现，才能分清没传、传 null 和传空串。
 */
@Data
@NoArgsConstructor
public class ProfilePatchDTO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    // 昵称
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

    // 是否传入昵称
    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    private boolean nicknamePresent;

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
        nicknamePresent = true;
        nickname = value == null ? null : value.strip();
    }

    /**
     * 设置邮箱地址，空白内容按 null 处理。
     *
     * @param value 请求传入的邮箱地址
     */
    public void setEmail(String value) {
        emailPresent = true;
        email = normalize(value);
    }

    /**
     * 设置头像地址，空白内容按 null 处理。
     *
     * @param value 请求传入的头像地址
     */
    public void setAvatar(String value) {
        avatarPresent = true;
        avatar = normalize(value);
    }

    /**
     * 设置个人简介，空白内容按 null 处理。
     *
     * @param value 请求传入的个人简介
     */
    public void setIntro(String value) {
        introPresent = true;
        intro = normalize(value);
    }

    /**
     * 检查资料修改请求至少包含一个字段，传入昵称时不能为 null。
     *
     * @return 是否提交了有效的资料修改
     */
    @AssertTrue(message = "{validation.profileChanges}")
    public boolean isValidPatch() {
        return (nicknamePresent || emailPresent || avatarPresent || introPresent)
                && (!nicknamePresent || nickname != null);
    }

    /**
     * 去掉可空资料的首尾空白，空白内容按清空处理。
     */
    private String normalize(String value) {
        return value == null || value.strip().isEmpty() ? null : value.strip();
    }

    /**
     * 判断请求中是否包含该字段。
     *
     * @return 是否显式提交了昵称
     */
    public boolean hasNickname() {
        return nicknamePresent;
    }

    /**
     * 判断请求中是否包含该字段。
     *
     * @return 是否显式提交了邮箱地址
     */
    public boolean hasEmail() {
        return emailPresent;
    }

    /**
     * 判断请求中是否包含该字段。
     *
     * @return 是否显式提交了头像地址
     */
    public boolean hasAvatar() {
        return avatarPresent;
    }

    /**
     * 判断请求中是否包含该字段。
     *
     * @return 是否显式提交了个人简介
     */
    public boolean hasIntro() {
        return introPresent;
    }
}
