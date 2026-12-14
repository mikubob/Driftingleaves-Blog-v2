package com.xuan.model;

import lombok.Data;

import java.time.LocalDateTime;

/** 判断评论可见性和回复层级所需的节点信息。 */
@Data
public class CommentNode {

    private Long commentId;
    private Long articleId;
    private Long userId;
    private Long parentId;
    private Long rootId;
    private Integer status;
    private LocalDateTime createTime;
}
