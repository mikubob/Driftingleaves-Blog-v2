package com.xuan.dto;

import com.xuan.entity.BlogArticle;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.ToString;
import lombok.experimental.SuperBuilder;

import java.io.Serial;
import java.time.LocalDateTime;

/**
 * 文章联表查询行对象 - 封装文章基础信息及关联作者与点赞展示数据
 * 继承文章实体，补充作者昵称、作者头像、点赞数和点赞时间字段，用于持久层联表查询映射，不直接作为 HTTP 响应返回
 */
@Data
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode(callSuper = true)
@ToString(callSuper = true)
public class ArticleRow extends BlogArticle {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 作者昵称
     */
    private String authorNickname;

    /**
     * 作者头像
     */
    private String authorAvatar;

    /**
     * 点赞数
     */
    private Long likeCount;

    /**
     * 点赞时间
     */
    private LocalDateTime likedAt;
}
