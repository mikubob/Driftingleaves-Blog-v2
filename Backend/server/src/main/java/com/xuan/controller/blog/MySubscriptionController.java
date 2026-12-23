package com.xuan.controller.blog;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.xuan.annotation.RateLimit;
import com.xuan.dto.SubscriptionWriteDTO;
import com.xuan.result.Result;
import com.xuan.service.ISubscriptionService;
import com.xuan.vo.SubscriptionVO;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 本人邮件订阅前端控制器 - 提供当前登录用户博客更新邮件订阅管理相关的 REST API 接口
 * 面向博客前台个人中心，提供本人邮件订阅状态查询、订阅申请（或重发确认邮件）与取消订阅功能
 */
@Slf4j
@RestController("meSubscriptionController")
@RequestMapping("/blog/me/rss-subscription")
@RequiredArgsConstructor
public class MySubscriptionController {

    private final ISubscriptionService subscriptionService;

    /**
     * 查询本人订阅状态
     * 此接口用于博客前台个人中心获取当前登录用户的博客更新邮件订阅状态与订阅详情
     *
     * @return 统一响应结果，包含本人订阅信息视图 {@link SubscriptionVO}，未申请时数据为 null
     */
    @GetMapping
    public Result<SubscriptionVO> own() {
        log.info("查询本人邮件订阅状态");
        return Result.ok(subscriptionService.own());
    }

    /**
     * 申请订阅或重发确认邮件
     * 此接口用于具备订阅权限的登录用户发起博客更新邮件订阅，或重新发送待确认的验证邮件，受按用户限流保护
     *
     * @param request 邮件订阅写入参数对象，包含接收更新通知的邮箱等订阅配置
     * @return 统一响应结果，包含最新订阅状态信息 {@link SubscriptionVO}
     */
    @PutMapping
    @SaCheckPermission("blog:rss:subscribe")
    @RateLimit(value = "subscription-request", limit = 5, dimension = RateLimit.Dimension.USER)
    public Result<SubscriptionVO> request(@Valid @RequestBody SubscriptionWriteDTO request) {
        log.info("申请邮件订阅");
        return Result.ok(subscriptionService.request(request));
    }

    /**
     * 取消本人邮件订阅
     * 此接口用于具备退订权限的登录用户主动关闭并取消自己的博客更新邮件订阅
     *
     * @return 统一响应结果，取消成功时数据为 null
     */
    @DeleteMapping
    @SaCheckPermission("blog:rss:unsubscribe")
    public Result<Void> cancel() {
        log.info("取消本人邮件订阅");
        subscriptionService.cancelOwn();
        return Result.ok(null);
    }
}
