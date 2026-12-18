package com.xuan.service;

import com.xuan.dto.PageViewCreateDTO;
import com.xuan.vo.TrackingResultVO;
import jakarta.servlet.http.HttpServletRequest;

/**
 * 访问采集业务接口，检查来源后，在同一事务中保存访客和浏览记录，不创建登录身份。
 */
public interface IAnalyticsService {

    /**
     * 校验站点归属并记录站点访问，从请求中解析可信客户端 IP 与 User-Agent。
     *
     * @param expectedSiteCode 接口所属端站点编码
     * @param request 访问记录参数
     * @param origin 请求来源
     * @param httpRequest 当前 HTTP 请求
     * @return 采集结果
     */
    TrackingResultVO trackSite(String expectedSiteCode, PageViewCreateDTO request, String origin,
            HttpServletRequest httpRequest);

    /**
     * 记录站点访问，保存规范化的客户端 IP，用户 ID 只取自有效会话。
     *
     * @param request 访问采集请求参数
     * @param origin 请求来源
     * @param ip 可信客户端 IP
     * @param userAgent 请求的 User-Agent
     * @return 访问记录结果
     */
    TrackingResultVO track(PageViewCreateDTO request, String origin, String ip, String userAgent);
}
