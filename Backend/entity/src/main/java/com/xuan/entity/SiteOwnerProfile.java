package com.xuan.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.xuan.entity.base.AuditedEntity;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.ToString;
import lombok.experimental.SuperBuilder;

import java.io.Serial;

/**
 * 站长资料实体类 - 表示全站共用的站长公开个人资料信息
 * 映射 site_owner_profile 表，供主页、博客侧栏与简历页面共享展示，采用单记录模式且主键固定为 1
 */
@Data
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode(callSuper = true)
@ToString(callSuper = true)
@TableName("site_owner_profile")
public class SiteOwnerProfile extends AuditedEntity {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 主键，站长资料ID，单站展示资料固定为 1，不随登录用户切换
     */
    @TableId(value = "profile_id", type = IdType.INPUT)
    private Long profileId;

    /**
     * 公开展示昵称
     */
    @TableField("nickname")
    private String nickname;

    /**
     * 个人标语或一句话介绍
     */
    @TableField("tagline")
    private String tagline;

    /**
     * 公开个人简介
     */
    @TableField("description")
    private String description;

    /**
     * 公开头像URL
     */
    @TableField("avatar")
    private String avatar;

    /**
     * 个人网站地址
     */
    @TableField("website")
    private String website;

    /**
     * 自愿公开的联系邮箱，独立维护，不作为账号登录邮箱
     */
    @TableField("public_email")
    private String publicEmail;

    /**
     * GitHub 主页地址
     */
    @TableField("github_url")
    private String githubUrl;

    /**
     * 公开所在地信息
     */
    @TableField("location")
    private String location;
}
