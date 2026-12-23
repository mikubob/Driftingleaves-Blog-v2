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
 * 个人资料局部更新请求参数对象 - 用于当前用户按需修改个人资料
 * 包含昵称、电子邮箱、新邮箱验证码、头像地址和个人简介；通过 setter 记录字段出现状态，以区分未提交、传 null 和传空字符串
 */
@Data
@NoArgsConstructor
public class ProfilePatchDTO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 用户昵称，长度 1-64 个字符，显式提交时不可为 null
     */
    @Size(min = 1, max = 64)
    private String nickname;

    /**
     * 电子邮箱地址，最多 254 个字符，空白内容按清空处理
     */
    @Email
    @Size(max = 254)
    private String email;

    /**
     * 新邮箱 6 位数字验证码，修改或绑定新邮箱时用于校验
     */
    @Pattern(regexp = "[0-9]{6}", message = "{validation.newEmailCode}")
    @ToString.Exclude
    private String emailCode;

    /**
     * 头像图片地址，最多 2048 个字符，空白内容按清空处理
     */
    @Size(max = 2048)
    private String avatar;

    /**
     * 个人简介，最多 500 个字符，空白内容按清空处理
     */
    @Size(max = 500)
    private String intro;

    /**
     * 标记请求中是否显式传入了昵称字段
     */
    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    private boolean nicknamePresent;

    /**
     * 标记请求中是否显式传入了邮箱字段
     */
    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    private boolean emailPresent;

    /**
     * 标记请求中是否显式传入了头像字段
     */
    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    private boolean avatarPresent;

    /**
     * 标记请求中是否显式传入了个人简介字段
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
     * 去掉可空资料字段的首尾空白，空白内容按清空处理。
     *
     * @param value 原始字段值
     * @return 清洗后的字符串，若为空白则返回 null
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
