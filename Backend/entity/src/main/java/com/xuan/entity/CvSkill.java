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
 * 简历技能实体类 - 表示个人简历中的专业技能展示信息
 * 映射 cv_skill 表，包含技能名称、说明、图标及展示顺序，通过启用状态控制是否对外公开展示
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

    /**
     * 主键，技能ID
     */
    @TableId(value = "skill_id", type = IdType.AUTO)
    private Long skillId;

    /**
     * 技能名称
     */
    @TableField("name")
    private String name;

    /**
     * 技能说明描述
     */
    @TableField("description")
    private String description;

    /**
     * 技能图标URL或前端白名单图标键
     */
    @TableField("icon")
    private String icon;

    /**
     * 排序权重，数值越小越靠前
     */
    @TableField("sort_order")
    private Integer sortOrder;

    /**
     * 展示状态：0-隐藏，1-展示
     */
    @TableField("status")
    private Integer status;
}
