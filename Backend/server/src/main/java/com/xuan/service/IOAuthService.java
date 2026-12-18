package com.xuan.service;

import com.xuan.dto.OAuthAuthorizeDTO.Operation;
import com.xuan.security.WebSession;
import com.xuan.vo.OAuthAuthorizeVO;

/**
 * 第三方授权业务接口，按发起端和浏览器隔离流程，绑定时记录原 Token 摘要。
 */
public interface IOAuthService {

    /**
     * 生成第三方授权地址，记录浏览器、平台和本次操作，绑定账号时还要检查原会话。
     *
     * @param side 发起授权的端
     * @param source 服务端启用的平台标识
     * @param operation 登录或绑定操作
     * @param browser HTTP 入口提供的浏览器随机标识，仅用于关联流程
     * @return 平台授权地址及流程有效秒数
     */
    OAuthAuthorizeVO authorize(WebSession side, String source, Operation operation, String browser);

    /**
     * 跨端回调先转回发起端。核对浏览器后一次性消费流程，不可信的流程直接报错。
     *
     * @param side 接收平台回调的端
     * @param source 回调路径中的平台标识
     * @param state 平台返回的流程随机值
     * @param code 平台授权码，取消或失败时可缺失
     * @param error 平台取消或失败标记，仅判断是否存在，不透传其内容
     * @param browser 当前浏览器 Cookie 中的随机标识
     * @return 跨端时返回发起端回调地址，同端完成后返回带票据或错误码的固定完成页地址
     */
    String callback(WebSession side, String source, String state, String code, String error, String browser);

    /**
     * 在发起端兑换授权结果，登录签发本端会话，绑定必须携带原 Token。
     *
     * @param side 发起授权的端，由兑换接口确定
     * @param ticket 固定完成页交回的一次性结果票据
     * @param browser 当前浏览器 Cookie 中的随机标识
     * @param expectedUserId 页面预期账号，仅用于核对 BIND
     * @return LOGIN 的本站会话结果，或 BIND 的绑定结果
     */
    Object exchange(WebSession side, String ticket, String browser, String expectedUserId);
}
