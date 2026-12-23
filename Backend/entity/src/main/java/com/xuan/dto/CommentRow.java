package com.xuan.dto;

import com.xuan.entity.BlogComment;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.ToString;
import lombok.experimental.SuperBuilder;

import java.io.Serial;

/**
 * 评论联表查询行对象 - 封装评论主体、作者展示资料、文章摘要与回复上下文的查询结果
 * 继承评论实体，补充评论作者昵称头像、所属文章标题别名、回复统计、被回复目标信息及身份徽标，用于持久层联表映射，避免查询完整用户资料
 */
@Data
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode(callSuper = true)
@ToString(callSuper = true)
public class CommentRow extends BlogComment {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 评论作者昵称
     */
    private String authorNickname;

    /**
     * 评论作者头像
     */
    private String authorAvatar;

    /**
     * 所属文章标题
     */
    private String articleTitle;

    /**
     * 所属文章 URL 别名
     */
    private String articleSlug;

    /**
     * 回复数量
     */
    private Long replyCount;

    /**
     * 是否存在子回复
     */
    private Boolean hasChildren;

    /**
     * 被回复人昵称
     */
    private String replyToNickname;

    /**
     * 被回复评论内容
     */
    private String replyToContent;

    /**
     * 是否为站点作者
     */
    private boolean siteAuthor;

    /**
     * 是否为站点管理员
     */
    private boolean siteAdmin;

    /**
     * 是否为当前文章作者
     */
    private boolean articleAuthor;
}
