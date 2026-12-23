package com.xuan.controller.common;

import com.xuan.context.WebSession;
import com.xuan.dto.OnlineTicketCreateDTO;
import com.xuan.dto.PageViewCreateDTO;
import com.xuan.result.Result;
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
 * 公共访问统计前端控制器 - 提供多站点页面访问采集与在线统计票据签发相关的 REST API 接口
 * 面向博客前台、简历页与个人主页三大公开站点，提供页面浏览上报及实时在线连接票据申请能力
 */
@Slf4j
@RestController
@RequiredArgsConstructor
public class PublicAnalyticsController {

    private final IAnalyticsService analyticsService;
    private final IOnlineService onlineService;

    /**
     * 记录博客端页面访问
     * 此接口用于采集博客前台的页面浏览事件，来源域名已由前置拦截器校验并写入请求属性
     *
     * @param body 页面访问记录参数对象，包含访问路径、来源页及访客标识等信息
     * @param origin 已校验通过的博客端请求来源 Origin
     * @param request 当前 HTTP 请求对象，用于解析客户端 IP 与浏览器特征
     * @return 统一响应结果，包含本次访问统计的采集结果 {@link TrackingResultVO}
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
     * 此接口用于采集简历页的页面浏览事件，并基于请求头 Origin 校验来源合法性
     *
     * @param body 页面访问记录参数对象，包含访问路径、来源页及访客标识等信息
     * @param request 当前 HTTP 请求对象，用于提取 Origin 请求头与客户端特征
     * @return 统一响应结果，包含本次访问统计的采集结果 {@link TrackingResultVO}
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
     * 此接口用于采集个人主页的页面浏览事件，并基于请求头 Origin 校验来源合法性
     *
     * @param body 页面访问记录参数对象，包含访问路径、来源页及访客标识等信息
     * @param request 当前 HTTP 请求对象，用于提取 Origin 请求头与客户端特征
     * @return 统一响应结果，包含本次访问统计的采集结果 {@link TrackingResultVO}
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
     * 此接口用于为博客前台签发建立在线人数统计连接所需的一次性票据，返回 HTTP 201 状态码
     *
     * @param body 在线票据创建参数对象，包含页面与客户端会话标识信息
     * @param origin 已校验通过的博客端请求来源 Origin
     * @param request 当前 HTTP 请求对象，用于提取客户端环境与安全校验
     * @return 统一响应结果，包含签发的在线统计票据信息 {@link OnlineTicketVO}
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
     * 此接口用于为简历页签发建立在线人数统计连接所需的一次性票据，返回 HTTP 201 状态码
     *
     * @param body 在线票据创建参数对象，包含页面与客户端会话标识信息
     * @param request 当前 HTTP 请求对象，用于提取 Origin 请求头与客户端信息
     * @return 统一响应结果，包含签发的在线统计票据信息 {@link OnlineTicketVO}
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
     * 此接口用于为个人主页签发建立在线人数统计连接所需的一次性票据，返回 HTTP 201 状态码
     *
     * @param body 在线票据创建参数对象，包含页面与客户端会话标识信息
     * @param request 当前 HTTP 请求对象，用于提取 Origin 请求头与客户端信息
     * @return 统一响应结果，包含签发的在线统计票据信息 {@link OnlineTicketVO}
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
