package com.xuan.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;

/**
 * 友链申请请求参数对象 - 封装前台用户提交友链申请的站点基础资料
 * 包含友站名称、站点地址、头像 URL 与简介描述，仅接收站点公开资料，适用于前台友链申请提交接口及后台友链写入基类
 */
@Data
@NoArgsConstructor
public class LinkApplicationDTO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 友站名称（长度 1-100 位）
     */
    @NotNull
    @Size(min = 1, max = 100)
    private String linkName;

    /**
     * 友站链接地址（长度 1-2048 位）
     */
    @NotNull
    @Size(min = 1, max = 2048)
    private String url;

    /**
     * 友站头像 URL（可选，最长 2048 位）
     */
    @Size(max = 2048)
    private String avatar;

    /**
     * 友站简介描述（可选，最长 255 位）
     */
    @Size(max = 255)
    private String description;

    /**
     * 去掉友站名称首尾的空白。
     *
     * @param value 请求传入的友站名称
     */
    public void setLinkName(String value) {
        linkName = value == null ? null : value.strip();
    }

    /**
     * 去掉友站地址首尾的空白。
     *
     * @param value 请求传入的链接地址
     */
    public void setUrl(String value) {
        url = value == null ? null : value.strip();
    }

    /**
     * 保存可空头像地址。
     *
     * @param value 请求传入的头像地址
     */
    public void setAvatar(String value) {
        avatar = clean(value);
    }

    /**
     * 保存可空友站简介。
     *
     * @param value 请求传入的描述
     */
    public void setDescription(String value) {
        description = clean(value);
    }

    /**
     * 可空文本去掉首尾空白，空串按清空处理。
     *
     * @param value 待清理的文本
     * @return 清理后的文本，空串或 null 返回 null
     */
    private String clean(String value) {
        return value == null || value.strip().isEmpty() ? null : value.strip();
    }
}
