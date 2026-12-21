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
 * 简历经历的类型、起止日期、正文和展示顺序，时间戳由数据库维护。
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

    // 经历ID
    @TableId(value = "experience_id", type = IdType.AUTO)
    private Long experienceId;

    // 经历类型 0-工作 1-项目 2-教育
    @TableField("experience_type")
    private Integer experienceType;

    // 标题
    @TableField("title")
    private String title;

    // 副标题
    @TableField("subtitle")
    private String subtitle;

    // 网站图标URL
    @TableField("logo_url")
    private String logoUrl;

    // 内容
    @TableField("content")
    private String content;

    // 开始日期
    @TableField("start_date")
    private LocalDate startDate;

    // 结束日期
    @TableField("end_date")
    private LocalDate endDate;

    // 排序权重
    @TableField("sort_order")
    private Integer sortOrder;

    // 状态
    @TableField("status")
    private Integer status;
}
