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
 * 友链基本资料。申请人和来源由专用查询读取，写入时由服务端指定。
 */
@Data
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode(callSuper = true)
@ToString(callSuper = true)
@TableName("blog_friend_link")
public class BlogFriendLink extends AuditedEntity {

    @Serial
    private static final long serialVersionUID = 1L;

    // 友链ID
    @TableId(value = "link_id", type = IdType.AUTO)
    private Long linkId;

    // 友情链接显示名称
    @TableField("link_name")
    private String linkName;

    // 友情链接目标URL
    @TableField("url")
    private String url;

    // 友链站点头像或图标URL
    @TableField("avatar")
    private String avatar;

    // 友链站点简介
    @TableField("description")
    private String description;

    // 排序值，数值越小越靠前
    @TableField("sort_order")
    private Integer sortOrder;

    // 0待审核 1展示 2驳回/下架
    @TableField("status")
    private Integer status;
}
