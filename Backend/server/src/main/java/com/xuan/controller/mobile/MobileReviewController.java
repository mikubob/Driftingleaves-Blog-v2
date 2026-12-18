package com.xuan.controller.mobile;

import com.xuan.result.Result;
import com.xuan.service.IMobileReviewService;
import com.xuan.service.IMobileReviewService.QueuePage;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 分页读取待审评论和留言。
 */
@Slf4j
@RestController
@RequestMapping("/mobile-admin/review")
@RequiredArgsConstructor
public class MobileReviewController {

    private final IMobileReviewService mobileReviewService;

    /**
     * 分页查询待审评论
     *
     * @param page 页码
     * @param pageSize 每页条数
     * @return 待审评论分页结果
     */
    @GetMapping("/comments")
    public Result<QueuePage> comments(
            @RequestParam(defaultValue = "1") @Min(1) @Max(100000) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(50) int pageSize) {
        log.info("分页查询待审评论");
        return Result.ok(mobileReviewService.comments(page, pageSize));
    }

    /**
     * 分页查询待审留言，私密留言只显示标记
     *
     * @param page 页码
     * @param pageSize 每页条数
     * @return 待审留言分页结果
     */
    @GetMapping("/messages")
    public Result<QueuePage> messages(
            @RequestParam(defaultValue = "1") @Min(1) @Max(100000) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(50) int pageSize) {
        log.info("分页查询待审留言");
        return Result.ok(mobileReviewService.messages(page, pageSize));
    }
}
