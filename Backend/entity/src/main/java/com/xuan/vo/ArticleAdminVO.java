package com.xuan.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.SuperBuilder;

import java.io.Serial;
import java.io.Serializable;
import java.math.BigInteger;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 后台文章视图对象 - 用于封装返回给前端的后台文章列表基础数据
 * 包含文章基础资料、作者、分类、标签、发布与可见性状态及互动计数，不携带大段正文，适用于后台文章管理列表展示。
 */
@Data
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
public class ArticleAdminVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 文章 ID
     */
    private Long articleId;

    /**
     * 作者 ID
     */
    private Long authorId;

    /**
     * 作者摘要信息
     */
    private UserSummaryVO author;

    /**
     * 分类信息
     */
    private CategoryAdminVO category;

    /**
     * 文章标题
     */
    private String title;

    /**
     * 文章 URL 别名
     */
    private String slug;

    /**
     * 文章摘要
     */
    private String summary;

    /**
     * 封面图 URL
     */
    private String coverUrl;

    /**
     * 文章类型
     */
    private Integer articleType;

    /**
     * 原文链接
     */
    private String originalUrl;

    /**
     * 文章状态
     */
    private Integer status;

    /**
     * 可见性
     */
    private Integer visibility;

    /**
     * 是否置顶
     */
    private Integer isTop;

    /**
     * 是否允许评论
     */
    private Integer allowComment;

    /**
     * 浏览量
     */
    private BigInteger viewCount;

    /**
     * 点赞数
     */
    private Long likeCount;

    /**
     * 评论数
     */
    private Long commentCount;

    /**
     * 发布时间
     */
    private LocalDateTime publishTime;

    /**
     * 删除时间
     */
    private LocalDateTime deletedAt;

    /**
     * 创建时间
     */
    private LocalDateTime createTime;

    /**
     * 更新时间
     */
    private LocalDateTime updateTime;

    /**
     * 标签列表
     */
    private List<TagAdminVO> tags;
}
