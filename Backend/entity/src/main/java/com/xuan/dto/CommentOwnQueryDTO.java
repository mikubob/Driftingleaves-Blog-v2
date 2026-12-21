package com.xuan.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.ToString;
import lombok.experimental.SuperBuilder;

import java.io.Serial;

/**
 * 本人查询不能传 userId，下架文章的评论也保留。
 */
@Data
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode(callSuper = true)
@ToString(callSuper = true)
public class CommentOwnQueryDTO extends DiscussionPageQueryDTO {

    @Serial
    private static final long serialVersionUID = 1L;

    // 文章ID
    private String articleId;

    // 状态
    @Min(0)
    @Max(2)
    private Integer status;
}
