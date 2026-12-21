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
 * 评论及作者展示资料的联表结果，避免读取完整用户资料。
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

    // 评论作者昵称
    private String authorNickname;

    // 评论作者头像
    private String authorAvatar;

    // 所属文章标题
    private String articleTitle;

    // 所属文章别名
    private String articleSlug;

    // 回复数量
    private Long replyCount;

    // 是否有子回复
    private Boolean hasChildren;

    // 被回复人昵称
    private String replyToNickname;

    // 被回复内容
    private String replyToContent;

    // 是否站点作者
    private boolean siteAuthor;

    // 是否站点管理员
    private boolean siteAdmin;

    // 是否文章作者
    private boolean articleAuthor;
}
