package com.xuan.service;

import com.xuan.result.PageResult;
import com.xuan.vo.MobileReviewItemVO;

/** 查询手机待审队列。 */
public interface IMobileReviewService {

    /**
     * 查询待审评论，按审核交集或只读查询范围限制文章作者。
     *
     * @param page 页码，从 1 开始
     * @param pageSize 每页记录数
     * @return 可见评论分页、实际范围和审核能力
     */
    QueuePage comments(int page, int pageSize);

    /**
     * 查询待审留言，查询权限必须为 ALL。
     *
     * @param page 页码，从 1 开始
     * @param pageSize 每页记录数
     * @return 全部待审留言分页及审核能力
     */
    QueuePage messages(int page, int pageSize);

    /**
     * 返回实际可见范围、是否能审核及分页记录。
     *
     * @param scope 实际可见的数据范围
     * @param canReview 是否允许审核
     * @param items 当前页的待审记录与分页统计
     */
    record QueuePage(String scope, boolean canReview, PageResult<MobileReviewItemVO> items) {
    }
}
