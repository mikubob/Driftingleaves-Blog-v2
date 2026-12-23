package com.xuan.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;

/**
 * 后台统计视图对象 - 用于封装返回给前端的站点核心统计指标数据
 * 包含浏览量、访客数、文章数、评论留言及待审核统计，按当前保留的明细统计并以十进制字符串返回，适用于后台仪表盘展示。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AdminStatisticsVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 浏览量（十进制字符串）
     */
    private String pageViewCount;

    /**
     * 访客数（十进制字符串）
     */
    private String visitorCount;

    /**
     * 新增访客数（十进制字符串）
     */
    private String newVisitorCount;

    /**
     * 文章总数（十进制字符串）
     */
    private String articleCount;

    /**
     * 已发布文章数（十进制字符串）
     */
    private String publishedArticleCount;

    /**
     * 评论总数（十进制字符串）
     */
    private String commentCount;

    /**
     * 留言总数（十进制字符串）
     */
    private String messageCount;

    /**
     * 待审核评论数（十进制字符串）
     */
    private String pendingCommentCount;

    /**
     * 待审核留言数（十进制字符串）
     */
    private String pendingMessageCount;
}
