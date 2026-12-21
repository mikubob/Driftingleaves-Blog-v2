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
 * 简历技能的图标、说明与展示顺序，启用状态决定是否公开。
 */
@Data
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode(callSuper = true)
@ToString(callSuper = true)
@TableName("cv_skill")
public class CvSkill extends AuditedEntity {

    @Serial
    private static final long serialVersionUID = 1L;

    // 技能ID
    @TableId(value = "skill_id", type = IdType.AUTO)
    private Long skillId;

    // 名称
    @TableField("name")
    private String name;

    // 描述
    @TableField("description")
    private String description;

    // 图标
    @TableField("icon")
    private String icon;

    // 排序权重
    @TableField("sort_order")
    private Integer sortOrder;

    // 状态
    @TableField("status")
    private Integer status;
}
