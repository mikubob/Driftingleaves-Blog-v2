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
 * 文章评论实体类 - 表示博客系统中的文章评论与回复信息
 * 映射 blog_comment 表，包含评论层级关系、内容、设备环境及审核状态；删除评论时连同全部子回复一并物理删除
 */
@Data
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode(callSuper = true)
@ToString(callSuper = true)
@TableName("blog_comment")
public class BlogComment extends AuditedEntity {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 主键，评论ID
     */
    @TableId(value = "comment_id", type = IdType.AUTO)
    private Long commentId;

    /**
     * 所属文章ID，关联 blog_article.article_id
     */
    @TableField("article_id")
    private Long articleId;

    /**
     * 评论作者用户ID，仅支持登录用户发表评论
     */
    @TableField("user_id")
    private Long userId;

    /**
     * 被回复的父评论ID，必须与当前评论属于同一篇文章，根评论为 NULL
     */
    @TableField("parent_id")
    private Long parentId;

    /**
     * 所属会话的顶层根评论ID，根评论本身为 NULL
     */
    @TableField("root_id")
    private Long rootId;

    /**
     * 评论正文，仅允许纯文本或经过白名单过滤的安全内容
     */
    @TableField("content")
    private String content;

    /**
     * 发布时的IP属地信息，仅保存地域文字，不公开原始IP地址
     */
    @TableField("location")
    private String location;

    /**
     * 发布时的操作系统类型
     */
    @TableField("user_agent_os")
    private String userAgentOs;

    /**
     * 发布时的浏览器类型
     */
    @TableField("user_agent_browser")
    private String userAgentBrowser;

    /**
     * 审核状态：0-待审核，1-通过，2-驳回
     */
    @TableField("status")
    private Integer status;
}
