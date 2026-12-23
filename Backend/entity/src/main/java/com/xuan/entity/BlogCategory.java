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
 * 文章分类实体类 - 表示博客系统中的文章分类信息
 * 映射 blog_category 表，一篇文章仅关联一个分类，包含分类名称、别名、排序与展示状态；归档按发布时间查询，不另建归档表
 */
@Data
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode(callSuper = true)
@ToString(callSuper = true)
@TableName("blog_category")
public class BlogCategory extends AuditedEntity {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 主键，分类ID
     */
    @TableId(value = "category_id", type = IdType.AUTO)
    private Long categoryId;

    /**
     * 分类名称，全局唯一
     */
    @TableField("category_name")
    private String categoryName;

    /**
     * 分类URL别名，全局唯一且区分大小写
     */
    @TableField("slug")
    private String slug;

    /**
     * 分类说明
     */
    @TableField("description")
    private String description;

    /**
     * 排序权重，数值越小越靠前
     */
    @TableField("sort_order")
    private Integer sortOrder;

    /**
     * 展示状态：0-隐藏，1-展示；隐藏分类不改变所属文章的发布状态
     */
    @TableField("status")
    private Integer status;
}
