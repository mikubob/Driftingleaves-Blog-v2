package com.xuan.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;
import java.math.BigInteger;
import java.time.LocalDateTime;

/**
 * 热门文章视图对象 - 用于封装返回给前端的热门文章榜单数据
 * 仅返回符合公开条件的文章，包含标题、摘要、封面、浏览与点赞统计及当前所选指标累计热度值，适用于前台热门榜与侧边栏推荐展示。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class HotArticleVO implements Serializable {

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

    /**
     * 文章摘要
     */
    private String summary;

    /**
     * 封面图 URL
     */
    private String coverUrl;

    /**
     * 浏览量
     */
    private BigInteger viewCount;

    /**
     * 点赞数
     */
    private Long likeCount;

    /**
     * 热度值（所选统计指标当前的累计数）
     */
    private BigInteger hotValue;

    /**
     * 发布时间
     */
    private LocalDateTime publishTime;
}
