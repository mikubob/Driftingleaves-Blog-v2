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
 * 个人评论查询请求参数对象 - 封装当前登录用户查询本人历史评论的筛选条件
 * 继承讨论分页查询参数，支持按文章 ID 与审核状态筛选，不接收 userId 参数，已下架文章下的本人评论仍保留展示，适用于个人评论列表查询接口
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

    /**
     * 所属文章 ID
     */
    private String articleId;

    /**
     * 评论审核状态（取值范围 0-2）
     */
    @Min(0)
    @Max(2)
    private Integer status;
}
