package com.xuan.service;

import com.xuan.vo.MobileSummaryVO;

/** 查询手机工作台摘要。 */
public interface IMobileSummaryService {

    /**
     * 查询当前账号在 UTC 当天的访问量及当前可审核的记录。
     *
     * @return UTC 当日访问量和可审核队列摘要，无权限的项目为空
     */
    MobileSummaryVO summary();
}
