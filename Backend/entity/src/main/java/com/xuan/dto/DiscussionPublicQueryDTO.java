package com.xuan.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.ToString;
import lombok.experimental.SuperBuilder;

import java.io.Serial;

/**
 * 公开讨论查询请求参数对象 - 封装前台分页查询根评论、根留言或子回复的筛选参数
 * 继承讨论分页查询参数，支持传入父级 ID 查询指定主题下的回复列表，适用于公开评论区与留言板分页接口
 */
@Data
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode(callSuper = true)
@ToString(callSuper = true)
public class DiscussionPublicQueryDTO extends DiscussionPageQueryDTO {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 父级评论或留言 ID（为空时查询根节点，传值时查询该节点下的回复）
     */
    private String parentId;
}
