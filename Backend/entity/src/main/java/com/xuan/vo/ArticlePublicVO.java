package com.xuan.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.SuperBuilder;

import java.io.Serial;
import java.io.Serializable;
import java.math.BigInteger;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 公开文章视图对象 - 用于封装返回给前端的前台公开文章列表与基础展示数据
 * 仅包含公开文章资料、作者公开信息、分类、标签及互动计数，不返回 Markdown 正文、后台状态及作者私人资料，适用于前台文章列表与卡片展示。
 */
@Data
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
public class ArticlePublicVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 文章 ID
     */
    private Long articleId;

    /**
     * 作者公开信息
     */
    private Author author;

    /**
     * 分类公开信息（分类隐藏时为 null）
     */
    private Category category;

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
     * 创建时间
     */
    private LocalDateTime createTime;

    /**
     * 更新时间
     */
    private LocalDateTime updateTime;

    /**
     * 标签列表（按标签 ID 从小到大返回）
     */
    private List<Tag> tags;

    /**
     * 公开作者内嵌视图对象 - 用于封装文章及评论关联的作者公开展示资料
     * 仅返回用户 ID、昵称与头像地址，不包含任何私人资料。
     */
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Author implements Serializable {

        @Serial
        private static final long serialVersionUID = 1L;

        /**
         * 用户 ID
         */
        private Long userId;

        /**
         * 用户昵称
         */
        private String nickname;

        /**
         * 头像 URL
         */
        private String avatar;
    }

    /**
     * 公开分类内嵌视图对象 - 用于封装文章关联的公开分类信息
     * 分类处于隐藏状态时，外层字段返回 null。
     */
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Category implements Serializable {

        @Serial
        private static final long serialVersionUID = 1L;

        /**
         * 分类 ID
         */
        private Long categoryId;

        /**
         * 分类名称
         */
        private String categoryName;

        /**
         * 分类 URL 别名
         */
        private String slug;

        /**
         * 分类描述
         */
        private String description;

        /**
         * 排序权重
         */
        private Integer sortOrder;
    }

    /**
     * 公开标签内嵌视图对象 - 用于封装文章关联的公开标签信息
     * 列表中的标签按标签 ID 从小到大排序返回。
     */
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Tag implements Serializable {

        @Serial
        private static final long serialVersionUID = 1L;

        /**
         * 标签 ID
         */
        private Long tagId;

        /**
         * 标签名称
         */
        private String tagName;

        /**
         * 标签 URL 别名
         */
        private String slug;
    }

    /**
     * 文章导航内嵌视图对象 - 用于封装上下篇及推荐文章的精简定位数据
     * 仅返回定位文章所需的 ID、标题与 URL 别名。
     */
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Navigation implements Serializable {

        @Serial
        private static final long serialVersionUID = 1L;

        /**
         * 文章 ID
         */
        private Long articleId;

        /**
         * 文章标题
         */
        private String title;

        /**
         * 文章 URL 别名
         */
        private String slug;
    }
}
