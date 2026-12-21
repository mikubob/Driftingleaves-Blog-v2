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
 * 文章标签字典，标签与文章的多对多关系单独保存。
 */
@Data
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode(callSuper = true)
@ToString(callSuper = true)
@TableName("blog_tag")
public class BlogTag extends AuditedEntity {

    @Serial
    private static final long serialVersionUID = 1L;

    // 标签ID
    @TableId(value = "tag_id", type = IdType.AUTO)
    private Long tagId;

    // 标签名称
    @TableField("tag_name")
    private String tagName;

    // 标签URL别名，唯一且区分大小写
    @TableField("slug")
    private String slug;
}
