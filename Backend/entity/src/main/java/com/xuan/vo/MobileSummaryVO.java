package com.xuan.vo;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/** 手机工作台摘要，未授权的指标和窗口返回 null。 */
public record MobileSummaryVO(Long userId, LocalDateTime asOf, LocalDate statisticsDate,
                              String pageViewCount, String commentReviewScope, String pendingCommentCount,
                              List<PendingItem> pendingComments, String messageReviewScope,
                              String pendingMessageCount, List<PendingItem> pendingMessages) {

    /** 提醒窗口只返回待审记录的标识和创建时间。 */
    public record PendingItem(Long id, LocalDateTime createTime) {
    }
}
