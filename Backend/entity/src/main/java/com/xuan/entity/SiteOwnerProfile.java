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
 * 保存全站共用的站长公开资料，固定记录ID为1。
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

    // 站长资料ID
    @TableId(value = "profile_id", type = IdType.INPUT)
    private Long profileId;

    // 昵称
    @TableField("nickname")
    private String nickname;

    // 个人标语
    @TableField("tagline")
    private String tagline;

    // 描述
    @TableField("description")
    private String description;

    // 头像URL
    @TableField("avatar")
    private String avatar;

    // 个人网站地址
    @TableField("website")
    private String website;

    // 公开联系邮箱
    @TableField("public_email")
    private String publicEmail;

    // GitHub地址
    @TableField("github_url")
    private String githubUrl;

    // 属地信息
    @TableField("location")
    private String location;
}
