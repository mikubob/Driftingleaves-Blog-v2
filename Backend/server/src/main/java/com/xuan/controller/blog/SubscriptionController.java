package com.xuan.controller.blog;

import com.xuan.annotation.RateLimit;
import com.xuan.dto.SubscriptionTicketDTO;
import com.xuan.result.Result;
import com.xuan.service.ISubscriptionService;
import com.xuan.vo.SubscriptionVO;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 公开邮件订阅前端控制器 - 提供基于邮件票据的博客订阅确认与退订相关的 REST API 接口
 * 面向博客前台未登录或邮件链接直达场景，支持凭一次性邮件票据完成订阅激活确认与快捷退订
 */
@Slf4j
@RestController("blogSubscriptionController")
@RequestMapping("/blog/rss-subscriptions")
@RequiredArgsConstructor
public class SubscriptionController {

    private final ISubscriptionService subscriptionService;

    /**
     * 凭请求体票据确认邮件订阅
     * 此接口用于前端打开确认邮件链接后自动以 POST 方式提交订阅确认票据，激活邮件订阅状态
     *
     * @param request 订阅票据参数对象，包含确认邮件中携带的一次性票据字符串
     * @return 统一响应结果，包含确认激活后的订阅信息视图 {@link SubscriptionVO}
     */
    @PostMapping("/confirm")
    @RateLimit(value = "subscription-confirm", limit = 10)
    public Result<SubscriptionVO> confirm(@Valid @RequestBody SubscriptionTicketDTO request) {
        return Result.ok(subscriptionService.confirm(request.getTicket()));
    }

    /**
     * 凭查询参数票据确认邮件订阅
     * 此接口用于支持通过浏览器或邮件客户端直接 GET 访问确认链接，凭查询参数票据激活邮件订阅
     *
     * @param ticket 确认邮件链接中携带的一次性订阅确认票据字符串
     * @return 统一响应结果，包含确认激活后的订阅信息视图 {@link SubscriptionVO}
     */
    @GetMapping("/confirm")
    @RateLimit(value = "subscription-confirm", limit = 10)
    public Result<SubscriptionVO> confirmLink(@RequestParam String ticket) {
        return Result.ok(subscriptionService.confirm(ticket));
    }

    /**
     * 根据邮件票据取消订阅
     * 此接口用于订阅者通过通知邮件中的退订链接提交票据，无需登录即可退订博客更新邮件
     *
     * @param request 退订票据参数对象，包含邮件中携带的退订票据字符串
     * @return 统一响应结果，退订成功时数据为 null
     */
    @PostMapping("/unsubscribe")
    @RateLimit(value = "subscription-unsubscribe", limit = 30)
    public Result<Void> cancel(@Valid @RequestBody SubscriptionTicketDTO request) {
        log.info("根据邮件票据取消订阅");
        subscriptionService.cancelTicket(request.getTicket());
        return Result.ok(null);
    }
}
