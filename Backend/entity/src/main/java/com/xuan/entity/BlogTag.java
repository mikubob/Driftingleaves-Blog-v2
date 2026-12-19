package com.xuan.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 文章标签字典，标签与文章的多对多关系单独保存。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@TableName("blog_tag")
public class BlogTag implements Serializable {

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

    // 创建时间由数据库填写，应用不用赋值
    @TableField("create_time")
    private LocalDateTime createTime;

    // 修改记录时数据库自动更新时间，应用不用赋值
    @TableField("update_time")
    private LocalDateTime updateTime;

}
