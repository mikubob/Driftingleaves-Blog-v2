package com.xuan.controller.mobile;

import com.xuan.result.Result;
import com.xuan.service.IMobileSummaryService;
import com.xuan.vo.MobileSummaryVO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 读取当前手机账号的工作台摘要。
 */
@Slf4j
@RestController
@RequestMapping("/mobile-admin")
@RequiredArgsConstructor
public class MobileSummaryController {

    private final IMobileSummaryService mobileSummaryService;

    /**
     * 查询手机后台工作台摘要
     *
     * @return 当前账号可查看的访问量和待审摘要
     */
    @GetMapping("/summary")
    public Result<MobileSummaryVO> summary() {
        log.info("查询手机后台工作台摘要");
        return Result.ok(mobileSummaryService.summary());
    }
}
