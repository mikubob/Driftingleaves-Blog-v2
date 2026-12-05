package com.xuan.service.mobile;

import com.xuan.result.PageResult;
import com.xuan.vo.MobileReviewItemVO;

/** 查询手机待审队列。 */
public interface IMobileReviewService {

    /** 查询待审评论，按审核交集或只读查询范围限制文章作者。 */
    QueuePage comments(int page, int pageSize);

    /** 查询待审留言，查询权限必须为 ALL。 */
    QueuePage messages(int page, int pageSize);

    /** 返回实际可见范围、是否能审核及分页记录。 */
    record QueuePage(String scope, boolean canReview, PageResult<MobileReviewItemVO> items) {
    }
}
