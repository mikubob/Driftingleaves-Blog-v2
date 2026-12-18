package com.xuan.controller.common;

import com.xuan.dto.OnlineTicketCreateDTO;
import com.xuan.dto.PageViewCreateDTO;
import com.xuan.result.Result;
import com.xuan.security.WebSession;
import com.xuan.service.IAnalyticsService;
import com.xuan.service.IOnlineService;
import com.xuan.vo.OnlineTicketVO;
import com.xuan.vo.TrackingResultVO;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * 博客、简历和主页的访问统计与在线票据接口
 */
@Slf4j
@RestController
@RequiredArgsConstructor
public class PublicAnalyticsController {

    private final IAnalyticsService analyticsService;
    private final IOnlineService onlineService;

    /**
     * 记录博客端页面访问
     *
     * @param body 访问记录参数
     * @param origin 已校验的请求来源
     * @param request 当前 HTTP 请求
     * @return 采集结果
     */
    @PostMapping("/blog/analytics/page-views")
    public Result<TrackingResultVO> trackBlog(@Valid @RequestBody PageViewCreateDTO body,
            @RequestAttribute(WebSession.VERIFIED_ORIGIN) String origin,
            HttpServletRequest request) {
        log.info("记录博客端页面访问");
        return Result.ok(analyticsService.trackSite("blog", body, origin, request));
    }

    /**
     * 记录简历端页面访问
     *
     * @param body 访问记录参数
     * @param request 当前 HTTP 请求
     * @return 采集结果
     */
    @PostMapping("/cv/analytics/page-views")
    public Result<TrackingResultVO> trackCv(@Valid @RequestBody PageViewCreateDTO body,
            HttpServletRequest request) {
        log.info("记录简历端页面访问");
        String origin = request.getHeader(HttpHeaders.ORIGIN);
        return Result.ok(analyticsService.trackSite("cv", body, origin, request));
    }

    /**
     * 记录主页端页面访问
     *
     * @param body 访问记录参数
     * @param request 当前 HTTP 请求
     * @return 采集结果
     */
    @PostMapping("/home/analytics/page-views")
    public Result<TrackingResultVO> trackHome(@Valid @RequestBody PageViewCreateDTO body,
            HttpServletRequest request) {
        log.info("记录主页端页面访问");
        String origin = request.getHeader(HttpHeaders.ORIGIN);
        return Result.ok(analyticsService.trackSite("home", body, origin, request));
    }

    /**
     * 生成博客端在线统计票据
     *
     * @param body 票据创建参数
     * @param origin 已校验的请求来源
     * @param request 当前 HTTP 请求
     * @return 在线统计票据
     */
    @PostMapping("/blog/analytics/online/tickets")
    @ResponseStatus(HttpStatus.CREATED)
    public Result<OnlineTicketVO> issueBlogTicket(@Valid @RequestBody OnlineTicketCreateDTO body,
            @RequestAttribute(WebSession.VERIFIED_ORIGIN) String origin,
            HttpServletRequest request) {
        log.info("生成博客端在线统计票据");
        return Result.ok(onlineService.issueForSite("blog", body, origin, request));
    }

    /**
     * 生成简历端在线统计票据
     *
     * @param body 票据创建参数
     * @param request 当前 HTTP 请求
     * @return 在线统计票据
     */
    @PostMapping("/cv/analytics/online/tickets")
    @ResponseStatus(HttpStatus.CREATED)
    public Result<OnlineTicketVO> issueCvTicket(@Valid @RequestBody OnlineTicketCreateDTO body,
            HttpServletRequest request) {
        log.info("生成简历端在线统计票据");
        String origin = request.getHeader(HttpHeaders.ORIGIN);
        return Result.ok(onlineService.issueForSite("cv", body, origin, request));
    }

    /**
     * 生成主页端在线统计票据
     *
     * @param body 票据创建参数
     * @param request 当前 HTTP 请求
     * @return 在线统计票据
     */
    @PostMapping("/home/analytics/online/tickets")
    @ResponseStatus(HttpStatus.CREATED)
    public Result<OnlineTicketVO> issueHomeTicket(@Valid @RequestBody OnlineTicketCreateDTO body,
            HttpServletRequest request) {
        log.info("生成主页端在线统计票据");
        String origin = request.getHeader(HttpHeaders.ORIGIN);
        return Result.ok(onlineService.issueForSite("home", body, origin, request));
    }
}
