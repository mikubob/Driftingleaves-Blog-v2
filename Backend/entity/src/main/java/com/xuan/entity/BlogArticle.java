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
import java.math.BigInteger;
import java.time.LocalDateTime;

/**
 * 文章实体类 - 表示博客系统中的文章基础资料信息
 * 映射 blog_article 表，包含文章元数据、分类归属与统计信息；发布状态、可见范围与回收站标记各自独立控制，正文内容拆分保存在单独表
 */
@Data
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode(callSuper = true)
@ToString(callSuper = true)
@TableName("blog_article")
public class BlogArticle extends AuditedEntity {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 主键，文章ID
     */
    @TableId(value = "article_id", type = IdType.AUTO)
    private Long articleId;

    /**
     * 作者用户ID，创建时取当前登录用户，不信任客户端提交的作者信息
     */
    @TableField("author_id")
    private Long authorId;

    /**
     * 所属分类ID，未分类或对应分类删除后为 NULL
     */
    @TableField("category_id")
    private Long categoryId;

    /**
     * 文章标题
     */
    @TableField("title")
    private String title;

    /**
     * 文章URL别名，全局唯一且区分大小写
     */
    @TableField("slug")
    private String slug;

    /**
     * 文章摘要，用于列表页及搜索结果展示
     */
    @TableField("summary")
    private String summary;

    /**
     * 文章封面图URL
     */
    @TableField("cover_url")
    private String coverUrl;

    /**
     * 文章类型：1-原创，2-转载，3-翻译
     */
    @TableField("article_type")
    private Integer articleType;

    /**
     * 原文链接，文章类型为转载或翻译时必填
     */
    @TableField("original_url")
    private String originalUrl;

    /**
     * 发布状态：0-草稿，1-已发布，2-下架
     */
    @TableField("status")
    private Integer status;

    /**
     * 可见范围：1-公开，2-私密；私密文章仅作者或具备对应 ALL 权限的管理员可读取
     */
    @TableField("visibility")
    private Integer visibility;

    /**
     * 是否置顶：0-否，1-是
     */
    @TableField("is_top")
    private Integer isTop;

    /**
     * 是否允许评论：0-否，1-是
     */
    @TableField("allow_comment")
    private Integer allowComment;

    /**
     * 累计阅读量，由后台定时同步更新
     */
    @TableField("view_count")
    private BigInteger viewCount;

    /**
     * 公开可见评论总数，评论写入或审核状态变更时维护
     */
    @TableField("comment_count")
    private Long commentCount;

    /**
     * 首次发布时间，首次发布时写入且后续编辑不覆盖
     */
    @TableField("publish_time")
    private LocalDateTime publishTime;

    /**
     * 回收站删除时间，NULL 表示正常状态，非 NULL 表示在回收站中且保留原 slug 占用
     */
    @TableField("deleted_at")
    private LocalDateTime deletedAt;
}
