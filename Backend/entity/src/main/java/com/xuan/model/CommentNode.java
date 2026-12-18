package com.xuan.model;

import lombok.Data;

import java.time.LocalDateTime;

/** 判断评论可见性和回复层级所需的节点信息。 */
@Data
public class CommentNode {

    /** 评论 ID。 */
    private Long commentId;
    /** 评论所属文章 ID。 */
    private Long articleId;
    /** 评论作者 ID。 */
    private Long userId;
    /** 直接回复的评论 ID。 */
    private Long parentId;
    /** 所在讨论的根评论 ID。 */
    private Long rootId;
    /** 评论审核状态。 */
    private Integer status;
    /** 评论创建时间。 */
    private LocalDateTime createTime;
}
