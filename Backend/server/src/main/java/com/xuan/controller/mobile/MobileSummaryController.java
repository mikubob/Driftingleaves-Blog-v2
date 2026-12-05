package com.xuan.controller.mobile;

import com.xuan.result.Result;
import com.xuan.service.mobile.IMobileSummaryService;
import com.xuan.vo.MobileSummaryVO;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 读取当前手机账号的工作台摘要。 */
@RestController
@RequestMapping("/mobile-admin")
@RequiredArgsConstructor
public class MobileSummaryController {

    private final IMobileSummaryService mobileSummaryService;

    /** 返回当前账号有权查看的访问量和待审摘要。 */
    @GetMapping("/summary")
    public Result<MobileSummaryVO> summary() {
        return Result.ok(mobileSummaryService.summary());
    }
}
