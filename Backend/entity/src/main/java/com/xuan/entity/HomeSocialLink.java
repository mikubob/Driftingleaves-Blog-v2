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
 * 主页社交链接及其展示顺序，停用后保留配置。
 */
@Data
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode(callSuper = true)
@ToString(callSuper = true)
@TableName("home_social_link")
public class HomeSocialLink extends AuditedEntity {

    @Serial
    private static final long serialVersionUID = 1L;

    // 社交链接ID
    @TableId(value = "social_id", type = IdType.AUTO)
    private Long socialId;

    // 名称
    @TableField("name")
    private String name;

    // 图标
    @TableField("icon")
    private String icon;

    // 链接地址
    @TableField("url")
    private String url;

    // 排序权重
    @TableField("sort_order")
    private Integer sortOrder;

    // 状态
    @TableField("status")
    private Integer status;
}
