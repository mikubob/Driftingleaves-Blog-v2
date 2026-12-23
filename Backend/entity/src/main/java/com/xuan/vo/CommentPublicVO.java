package com.xuan.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 公开评论视图对象 - 用于封装返回给前端的文章评论展示数据
 * 包含审核通过的评论及当前用户自己的待审、驳回评论，附带作者公开资料、回复统计与身份标识，不含邮箱等敏感信息，适用于前台文章评论区展示。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CommentPublicVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 评论 ID
     */
    private Long commentId;

    /**
     * 文章 ID
     */
    private Long articleId;

    /**
     * 父评论 ID
     */
    private Long parentId;

    /**
     * 评论内容
     */
    private String content;

    /**
     * 评论属地信息
     */
    private String location;

    /**
     * 客户端操作系统
     */
    private String userAgentOs;

    /**
     * 客户端浏览器
     */
    private String userAgentBrowser;

    /**
     * 审核状态
     */
    private Integer status;

    /**
     * 创建时间
     */
    private LocalDateTime createTime;

    /**
     * 更新时间
     */
    private LocalDateTime updateTime;

    /**
     * 评论作者公开展示信息
     */
    private ArticlePublicVO.Author author;

    /**
     * 回复数量
     */
    private Long replyCount;

    /**
     * 被回复目标信息
     */
    private DiscussionReplyTargetVO replyTarget;

    /**
     * 是否可回复
     */
    private boolean replyable;

    /**
     * 是否站点作者
     */
    private boolean siteAuthor;

    /**
     * 是否站点管理员
     */
    private boolean siteAdmin;
}
