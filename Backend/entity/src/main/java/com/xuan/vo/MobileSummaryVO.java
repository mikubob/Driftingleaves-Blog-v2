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

/** 手机工作台摘要，未授权的指标和窗口返回 null。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class MobileSummaryVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /** 当前用户 ID */
    private Long userId;

    /** 摘要生成时间 */
    private LocalDateTime asOf;

    /** 统计日期 */
    private LocalDate statisticsDate;

    /** 当日浏览量 */
    private String pageViewCount;

    /** 评论审核范围 */
    private String commentReviewScope;

    /** 待审评论数 */
    private String pendingCommentCount;

    /** 用于提醒的待审评论 */
    private List<MobilePendingItemVO> pendingComments;

    /** 留言审核范围 */
    private String messageReviewScope;

    /** 待审留言数 */
    private String pendingMessageCount;

    /** 用于提醒的待审留言 */
    private List<MobilePendingItemVO> pendingMessages;
}
