package com.xuan.service.mobile;

import com.xuan.vo.MobileSummaryVO;

/** 查询手机工作台摘要。 */
public interface IMobileSummaryService {

    /** 查询当前账号在 UTC 当天的访问量及当前可审核的记录。 */
    MobileSummaryVO summary();
}
