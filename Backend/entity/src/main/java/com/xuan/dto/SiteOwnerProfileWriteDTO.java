package com.xuan.dto;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.AccessLevel;
import lombok.Data;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.io.Serial;
import java.io.Serializable;
import java.util.HashSet;
import java.util.Set;

/**
 * 站长资料写入请求参数对象 - 用于后台首次设置或全量替换站长公开信息
 * 包含昵称、个人标语、简介描述、头像、个人网站、公开联系邮箱、GitHub 地址与属地信息；全部字段（含可空字段）均须显式提交，联系邮箱由管理员明确公开
 */
@Data
@NoArgsConstructor
public class SiteOwnerProfileWriteDTO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 站长昵称，长度 1-64 个字符
     */
    @NotNull
    @Size(min = 1, max = 64)
    private String nickname;

    /**
     * 个人标语，最多 100 个字符
     */
    @NotNull
    @Size(max = 100)
    private String tagline;

    /**
     * 站长个人描述，长度 1-500 个字符
     */
    @Size(min = 1, max = 500)
    private String description;

    /**
     * 头像图片地址，长度 1-2048 个字符
     */
    @Size(min = 1, max = 2048)
    private String avatar;

    /**
     * 个人网站地址，长度 1-2048 个字符
     */
    @Size(min = 1, max = 2048)
    private String website;

    /**
     * 对外公开的联系邮箱，长度 1-254 个字符
     */
    @Email
    @Size(min = 1, max = 254)
    private String publicEmail;

    /**
     * GitHub 主页地址，长度 1-2048 个字符
     */
    @Size(min = 1, max = 2048)
    private String githubUrl;

    /**
     * 所在地或属地信息，长度 1-100 个字符
     */
    @Size(min = 1, max = 100)
    private String location;

    /**
     * 请求中显式提交的字段名集合，用于区分漏传与主动传入 null
     */
    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    private final Set<String> present = new HashSet<>();

    /**
     * 设置昵称，去掉首尾空白。
     *
     * @param value 请求传入的昵称
     */
    public void setNickname(String value) {
        present.add("nickname");
        nickname = value == null ? null : value.strip();
    }

    /**
     * 设置个人标语，去掉首尾空白。
     *
     * @param value 请求传入的个人标语
     */
    public void setTagline(String value) {
        present.add("tagline");
        tagline = value == null ? null : value.strip();
    }

    /**
     * 设置描述，去掉首尾空白。
     *
     * @param value 请求传入的描述
     */
    public void setDescription(String value) {
        present.add("description");
        description = value == null ? null : value.strip();
    }

    /**
     * 设置头像地址，去掉首尾空白。
     *
     * @param value 请求传入的头像地址
     */
    public void setAvatar(String value) {
        present.add("avatar");
        avatar = value == null ? null : value.strip();
    }

    /**
     * 设置个人网站地址，去掉首尾空白。
     *
     * @param value 请求传入的个人网站地址
     */
    public void setWebsite(String value) {
        present.add("website");
        website = value == null ? null : value.strip();
    }

    /**
     * 设置公开邮箱，去掉首尾空白。
     *
     * @param value 请求传入的公开邮箱
     */
    public void setPublicEmail(String value) {
        present.add("publicEmail");
        publicEmail = value == null ? null : value.strip();
    }

    /**
     * 设置GitHub 地址，去掉首尾空白。
     *
     * @param value 请求传入的GitHub 地址
     */
    public void setGithubUrl(String value) {
        present.add("githubUrl");
        githubUrl = value == null ? null : value.strip();
    }

    /**
     * 设置所在地，去掉首尾空白。
     *
     * @param value 请求传入的所在地
     */
    public void setLocation(String value) {
        present.add("location");
        location = value == null ? null : value.strip();
    }

    /**
     * 创建和替换都必须提供可空字段，防止漏传被当作清空。
     *
     * @return 所需字段是否已显式提交
     */
    @AssertTrue(message = "{validation.formReopen}")
    public boolean isComplete() {
        return present.size() == 8;
    }
}
