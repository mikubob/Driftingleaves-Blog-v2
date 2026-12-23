package com.xuan.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;

/**
 * 公开站长资料视图对象 - 用于封装返回给前端的站点主人对外展示数据
 * 包含昵称、标语、简介、头像及公开联系方式（不含用户 ID、登录邮箱或管理时间），适用于前台主页与关于页站长名片展示场景
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SiteOwnerProfilePublicVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 站长昵称
     */
    private String nickname;

    /**
     * 个人标语
     */
    private String tagline;

    /**
     * 个人简介描述
     */
    private String description;

    /**
     * 头像URL
     */
    private String avatar;

    /**
     * 个人网站地址
     */
    private String website;

    /**
     * 公开联系邮箱
     */
    private String publicEmail;

    /**
     * GitHub 主页地址
     */
    private String githubUrl;

    /**
     * 属地信息
     */
    private String location;
}
