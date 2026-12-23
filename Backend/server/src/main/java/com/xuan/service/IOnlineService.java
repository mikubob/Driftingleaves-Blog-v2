package com.xuan.service;

import com.xuan.dto.OnlineTicketCreateDTO;
import com.xuan.vo.OnlineTicketVO;
import com.xuan.websocket.OnlineBinding;
import jakarta.servlet.http.HttpServletRequest;

/**
 * 在线统计服务接口 - 定义实时在线连接票据签发、握手核销与会话活性校验相关的业务操作方法
 * 涵盖来源站点匹配、IP 与浏览器限流、一次性 WebSocket 握手票据消费及已登录在线成员状态复核
 */
public interface IOnlineService {

    /**
     * 校验接口所属站点归属并签发在线统计票据
     * 拒绝跨端为其他站点申请票据，从 HTTP 请求中按可信代理配置解析客户端 IP 后签发票据
     *
     * @param expectedSiteCode 接口所属端的站点编码
     * @param request 在线统计票据创建参数
     * @param origin 请求来源 Origin
     * @param httpRequest 当前 HTTP 请求对象
     * @return 短期有效的一次性在线统计票据视图
     */
    OnlineTicketVO issueForSite(String expectedSiteCode, OnlineTicketCreateDTO request, String origin,
            HttpServletRequest httpRequest);

    /**
     * 校验来源与可选登录态后签发一次性在线统计票据
     * 按客户端 IP 和浏览器维度执行限流并绑定当前可选登录会话摘要，签票阶段不增加在线人数
     *
     * @param request 在线统计票据创建参数
     * @param origin 请求来源 Origin
     * @param ip 已解析的可信客户端 IP
     * @return 短期有效的一次性在线统计票据视图
     */
    OnlineTicketVO issue(OnlineTicketCreateDTO request, String origin, String ip);

    /**
     * 在 WebSocket 握手阶段校验并一次性消费在线统计票据
     * 核对握手站点编码、请求来源及原登录身份有效性，全部通过后原子消费票据并返回绑定信息
     *
     * @param ticket 客户端握手提交的一次性票据字符串
     * @param site 握手端点对应的站点编码
     * @param origin 握手请求的来源 Origin
     * @return 已核验的在线连接绑定上下文对象
     */
    OnlineBinding consume(String ticket, String site, String origin);

    /**
     * 复核在线连接绑定中登录成员的原会话与账号状态
     * 匿名访客直接放行，已登录成员若原会话失效或账号被停用则抛出异常且不得降级为访客
     *
     * @param binding 待复核的在线连接绑定上下文对象
     */
    void requireActive(OnlineBinding binding);
}
