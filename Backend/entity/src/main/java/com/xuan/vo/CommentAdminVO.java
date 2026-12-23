package com.xuan.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.ToString;
import lombok.experimental.SuperBuilder;

import java.io.Serial;

/**
 * 后台评论视图对象 - 用于封装返回给前端的后台评论列表与详情数据
 * 继承本人评论基础字段，补充作者公开展示资料、子回复标记、被回复目标信息及作者/管理员身份标识，文章标题按后台权限返回，适用于后台评论管理与审核场景。
 */
@Data
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode(callSuper = true)
@ToString(callSuper = true)
public class CommentAdminVO extends CommentOwnVO {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 评论作者公开展示信息
     */
    private ArticlePublicVO.Author author;

    /**
     * 后台列表是否有直接回复（详情未查询时为 null）
     */
    private Boolean hasChildren;

    /**
     * 被回复目标信息
     */
    private DiscussionReplyTargetVO replyTarget;

    /**
     * 是否文章作者
     */
    private boolean articleAuthor;

    /**
     * 是否站点作者
     */
    private boolean siteAuthor;

    /**
     * 是否站点管理员
     */
    private boolean siteAdmin;
}
