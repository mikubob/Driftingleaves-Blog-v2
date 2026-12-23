package com.xuan.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 移动端工作台摘要视图对象 - 用于封装返回给前端的移动端首页概览数据
 * 包含当日浏览量以及评论、留言待审数量和提醒列表（未授权的指标和窗口返回 null），适用于移动端工作台首页展示场景
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class MobileSummaryVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 当前用户ID
     */
    private Long userId;

    /**
     * 摘要生成时间
     */
    private LocalDateTime asOf;

    /**
     * 统计日期
     */
    private LocalDate statisticsDate;

    /**
     * 当日浏览量（大整数字符串化）
     */
    private String pageViewCount;

    /**
     * 评论审核范围
     */
    private String commentReviewScope;

    /**
     * 待审评论数（大整数字符串化）
     */
    private String pendingCommentCount;

    /**
     * 用于提醒的待审评论列表
     */
    private List<MobilePendingItemVO> pendingComments;

    /**
     * 留言审核范围
     */
    private String messageReviewScope;

    /**
     * 待审留言数（大整数字符串化）
     */
    private String pendingMessageCount;

    /**
     * 用于提醒的待审留言列表
     */
    private List<MobilePendingItemVO> pendingMessages;
}
