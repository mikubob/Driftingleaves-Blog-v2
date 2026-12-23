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
import java.time.LocalDate;

/**
 * 简历经历实体类 - 表示个人简历中的教育、工作与项目经历信息
 * 映射 cv_experience 表，包含经历类型、起止日期、Markdown 正文、展示顺序与状态，审计时间戳由数据库维护
 */
@Data
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode(callSuper = true)
@ToString(callSuper = true)
@TableName("cv_experience")
public class CvExperience extends AuditedEntity {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 主键，经历ID
     */
    @TableId(value = "experience_id", type = IdType.AUTO)
    private Long experienceId;

    /**
     * 经历类型：0-教育经历，1-工作或实习经历，2-项目经历
     */
    @TableField("experience_type")
    private Integer experienceType;

    /**
     * 经历标题，如学校、公司或项目名称
     */
    @TableField("title")
    private String title;

    /**
     * 经历副标题，如专业、职位或项目角色
     */
    @TableField("subtitle")
    private String subtitle;

    /**
     * 校徽、公司或项目图标URL
     */
    @TableField("logo_url")
    private String logoUrl;

    /**
     * 经历详情内容，支持 Markdown 格式，渲染输出前由应用过滤不安全内容
     */
    @TableField("content")
    private String content;

    /**
     * 经历开始日期
     */
    @TableField("start_date")
    private LocalDate startDate;

    /**
     * 经历结束日期，为 NULL 表示至今
     */
    @TableField("end_date")
    private LocalDate endDate;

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
