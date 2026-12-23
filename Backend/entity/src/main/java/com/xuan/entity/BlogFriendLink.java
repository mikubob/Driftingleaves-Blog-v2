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
 * 友情链接实体类 - 表示博客系统中的友情链接基本资料信息
 * 映射 blog_friend_link 表，包含友链名称、目标地址、图标简介及审核状态；申请人和来源字段由专用查询读取，写入时由服务端指定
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

    /**
     * 主键，友链ID
     */
    @TableId(value = "link_id", type = IdType.AUTO)
    private Long linkId;

    /**
     * 友情链接显示名称
     */
    @TableField("link_name")
    private String linkName;

    /**
     * 友情链接目标URL
     */
    @TableField("url")
    private String url;

    /**
     * 友链站点头像或图标URL
     */
    @TableField("avatar")
    private String avatar;

    /**
     * 友链站点简介
     */
    @TableField("description")
    private String description;

    /**
     * 排序权重，数值越小越靠前
     */
    @TableField("sort_order")
    private Integer sortOrder;

    /**
     * 审核与展示状态：0-待审核，1-展示，2-驳回或下架
     */
    @TableField("status")
    private Integer status;
}
