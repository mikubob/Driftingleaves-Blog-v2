package com.xuan.service;

import com.xuan.result.PageResult;
import com.xuan.vo.MobileReviewItemVO;
import com.xuan.vo.MobileSummaryVO;

/**
 * 手机后台工作台服务接口 - 定义移动端管理摘要与待审队列查询相关的业务操作方法
 * 涵盖 UTC 当日访问概览、评论与留言待审队列分页以及按权限范围动态计算可审核能力
 */
public interface IMobileAdminService {

    /**
     * 查询手机后台工作台摘要数据
     * 统计当前账号在 UTC 当天的访问量及各业务可审核待办数，无对应权限的统计项返回空
     *
     * @return UTC 当日访问量及可审核待办摘要视图
     */
    MobileSummaryVO summary();

    /**
     * 分页查询移动端待审核评论队列
     * 按评论审核权限交集或只读查询范围限制文章作者归属，并同步返回当前可见范围与审核能力标识
     *
     * @param page 页码，从 1 开始
     * @param pageSize 每页返回的待审记录条数
     * @return 包含数据范围、审核能力标记及待审评论分页的队列视图
     */
    QueuePage comments(int page, int pageSize);

    /**
     * 分页查询移动端待审核留言队列
     * 要求当前账号具备留言的 ALL 查询权限，返回全部待审留言分页及是否允许审核的能力标识
     *
     * @param page 页码，从 1 开始
     * @param pageSize 每页返回的待审记录条数
     * @return 包含数据范围、审核能力标记及待审留言分页的队列视图
     */
    QueuePage messages(int page, int pageSize);

    /**
     * 移动端待审队列分页结果记录
     * 封装当前账号的实际可见数据范围、是否具备审核操作权限以及对应分页记录
     *
     * @param scope 当前账号实际生效的可见数据范围（如 ALL 或 SELF）
     * @param canReview 当前账号是否具备对该队列执行审核操作的权限
     * @param items 当前页的待审核条目列表与分页统计信息
     */
    record QueuePage(String scope, boolean canReview, PageResult<MobileReviewItemVO> items) {
    }
}
