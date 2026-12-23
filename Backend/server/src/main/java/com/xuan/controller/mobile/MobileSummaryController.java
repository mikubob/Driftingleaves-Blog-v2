package com.xuan.controller.mobile;

import com.xuan.result.Result;
import com.xuan.service.IMobileAdminService;
import com.xuan.vo.MobileSummaryVO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 手机端工作台摘要前端控制器 - 提供移动端概览数据查询相关的 REST API 接口
 * 面向手机管理端，提供当前管理员权限范围内站点访问量与待审事项汇总统计功能
 */
@Slf4j
@RestController
@RequestMapping("/mobile-admin")
@RequiredArgsConstructor
public class MobileSummaryController {

    private final IMobileAdminService mobileAdminService;

    /**
     * 查询手机后台工作台摘要
     * 此接口用于手机管理端首页获取当前账号可查看的站点访问统计与待审核数量汇总信息
     *
     * @return 统一响应结果，包含工作台访问量与待审摘要视图 {@link MobileSummaryVO}
     */
    @GetMapping("/summary")
    public Result<MobileSummaryVO> summary() {
        log.info("查询手机后台工作台摘要");
        return Result.ok(mobileAdminService.summary());
    }
}
