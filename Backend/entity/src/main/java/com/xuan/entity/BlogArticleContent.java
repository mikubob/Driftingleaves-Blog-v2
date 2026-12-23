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
 * 文章正文实体类 - 表示博客文章的正文内容信息
 * 映射 blog_article_content 表，与文章基础资料一对一拆分存储，避免列表查询读取大字段内容
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@TableName("blog_article_content")
public class BlogArticleContent implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 主键，文章ID，关联 blog_article.article_id
     */
    @TableId(value = "article_id", type = IdType.INPUT)
    private Long articleId;

    /**
     * Markdown 格式的文章正文原文
     */
    @TableField("markdown_content")
    private String markdownContent;

    /**
     * 可选的 HTML 渲染缓存，输出到前端前仍须过滤不安全内容
     */
    @TableField("html_content")
    private String htmlContent;

    /**
     * 最后更新时间，记录修改时由数据库自动更新，应用层无需赋值
     */
    @TableField("update_time")
    private LocalDateTime updateTime;
}
