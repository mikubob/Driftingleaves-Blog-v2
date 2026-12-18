package com.xuan.vo;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 手机工作台摘要，未授权的指标和窗口返回 null。
 *
 * @param userId 当前用户 ID
 * @param asOf 摘要生成时间
 * @param statisticsDate 统计日期
 * @param pageViewCount 当日浏览量
 * @param commentReviewScope 评论审核范围
 * @param pendingCommentCount 待审评论数
 * @param pendingComments 用于提醒的待审评论
 * @param messageReviewScope 留言审核范围
 * @param pendingMessageCount 待审留言数
 * @param pendingMessages 用于提醒的待审留言
 */
public record MobileSummaryVO(Long userId, LocalDateTime asOf, LocalDate statisticsDate,
                              String pageViewCount, String commentReviewScope, String pendingCommentCount,
                              List<PendingItem> pendingComments, String messageReviewScope,
                              String pendingMessageCount, List<PendingItem> pendingMessages) {

    /**
     * 提醒窗口只返回待审记录的标识和创建时间。
     *
     * @param id 记录 ID
     * @param createTime 创建时间
     */
    public record PendingItem(Long id, LocalDateTime createTime) {
    }
}
