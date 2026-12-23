package com.xuan.controller.mobile;

import com.xuan.result.Result;
import com.xuan.service.IMobileAdminService;
import com.xuan.service.IMobileAdminService.QueuePage;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 手机端审核前端控制器 - 提供移动端待审内容查询相关的 REST API 接口
 * 面向手机管理端，提供待审核文章评论与待审核访客留言的分页列表查看能力
 */
@Slf4j
@RestController
@RequestMapping("/mobile-admin/review")
@RequiredArgsConstructor
public class MobileReviewController {

    private final IMobileAdminService mobileAdminService;

    /**
     * 分页查询待审评论
     * 此接口用于手机管理端按页拉取当前账号权限范围内的待审核评论队列
     *
     * @param page 当前页码，默认 1，范围 1 至 100000
     * @param pageSize 每页条数，默认 20，范围 1 至 50
     * @return 统一响应结果，包含待审评论队列分页数据 {@link QueuePage}
     */
    @GetMapping("/comments")
    public Result<QueuePage> comments(
            @RequestParam(defaultValue = "1") @Min(1) @Max(100000) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(50) int pageSize) {
        log.info("分页查询待审评论");
        return Result.ok(mobileAdminService.comments(page, pageSize));
    }

    /**
     * 分页查询待审留言
     * 此接口用于手机管理端按页拉取待审核留言队列，其中私密留言仅展示隐私标记而不暴露正文内容
     *
     * @param page 当前页码，默认 1，范围 1 至 100000
     * @param pageSize 每页条数，默认 20，范围 1 至 50
     * @return 统一响应结果，包含待审留言队列分页数据 {@link QueuePage}
     */
    @GetMapping("/messages")
    public Result<QueuePage> messages(
            @RequestParam(defaultValue = "1") @Min(1) @Max(100000) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(50) int pageSize) {
        log.info("分页查询待审留言");
        return Result.ok(mobileAdminService.messages(page, pageSize));
    }
}
