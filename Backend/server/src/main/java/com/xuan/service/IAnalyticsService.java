package com.xuan.service;

import com.xuan.dto.PageViewCreateDTO;
import com.xuan.vo.TrackingResultVO;
import jakarta.servlet.http.HttpServletRequest;

/**
 * 访问采集服务接口 - 定义站点访问埋点与访客记录管理相关的业务操作方法
 * 涵盖来源站点校验、可信客户端信息解析以及同一事务内的访客与浏览记录持久化，不创建登录身份
 */
public interface IAnalyticsService {

    /**
     * 校验站点归属并采集指定端点的访问记录
     * 从 HTTP 请求中按可信代理规则解析客户端 IP 与 User-Agent，拒绝跨站点伪造上报
     *
     * @param expectedSiteCode 接口所属端的站点编码
     * @param request 访问记录采集参数
     * @param origin 请求来源 Origin
     * @param httpRequest 当前 HTTP 请求对象
     * @return 访客及浏览记录采集结果视图
     */
    TrackingResultVO trackSite(String expectedSiteCode, PageViewCreateDTO request, String origin,
            HttpServletRequest httpRequest);

    /**
     * 记录站点访问并同步更新访客档案
     * 在同一事务内保存规范化客户端 IP、访客信息与页面浏览记录，用户 ID 仅取自当前有效会话
     *
     * @param request 访问采集请求参数
     * @param origin 请求来源 Origin
     * @param ip 已解析的可信客户端 IP
     * @param userAgent 请求携带的 User-Agent 标识
     * @return 访客及浏览记录采集结果视图
     */
    TrackingResultVO track(PageViewCreateDTO request, String origin, String ip, String userAgent);
}
