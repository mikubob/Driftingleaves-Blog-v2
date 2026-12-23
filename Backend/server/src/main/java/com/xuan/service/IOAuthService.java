package com.xuan.service;

import com.xuan.context.WebSession;
import com.xuan.enumeration.OAuthOperation;
import com.xuan.vo.OAuthAuthorizeVO;

/**
 * 第三方授权服务接口 - 定义 OAuth 授权流程发起、回调处理与票据兑换管理相关的业务操作方法
 * 涵盖按发起端与浏览器标识隔离授权上下文、跨端回调安全回跳以及绑定场景下的原 Token 摘要核验
 */
public interface IOAuthService {

    /**
     * 生成第三方平台授权跳转地址并登记授权流程
     * 记录发起端、浏览器标识、目标平台与操作类型，绑定操作额外校验当前登录会话并留存原 Token 摘要
     *
     * @param side 发起授权的登录端标识
     * @param source 服务端已启用的第三方平台标识
     * @param operation 本次授权执行的业务操作（登录或绑定）
     * @param browser HTTP 入口提供的浏览器随机标识，仅用于关联同浏览器流程
     * @return 平台授权跳转地址及流程有效秒数视图
     */
    OAuthAuthorizeVO authorize(WebSession side, String source, OAuthOperation operation, String browser);

    /**
     * 处理第三方平台授权回调并生成目标跳转地址
     * 跨端接收回调时先转发回发起端，同端核对浏览器标识后一次性消费流程，异常或不可信流程直接报错
     *
     * @param side 接收平台回调的登录端标识
     * @param source 回调路径中的第三方平台标识
     * @param state 平台回传的授权流程随机 state 值
     * @param code 平台返回的授权码，用户取消或授权失败时可为空
     * @param error 平台取消或失败标记，仅判断是否存在而不透传其原始内容
     * @param browser 当前浏览器 Cookie 中的随机标识
     * @return 跨端时返回发起端回调地址，同端完成后返回携带票据或错误码的固定完成页地址
     */
    String callback(WebSession side, String source, String state, String code, String error, String browser);

    /**
     * 在发起端兑换第三方授权一次性结果票据
     * 核对浏览器标识并消费票据，登录场景签发本端会话，绑定场景必须复核原 Token 及预期账号
     *
     * @param side 发起授权的登录端标识，由兑换接口决定
     * @param ticket 固定完成页回传的一次性结果票据
     * @param browser 当前浏览器 Cookie 中的随机标识
     * @param expectedUserId 页面提交的预期绑定账号 ID，仅在 BIND 场景下核对
     * @return LOGIN 场景返回本站登录会话结果，BIND 场景返回第三方绑定视图
     */
    Object exchange(WebSession side, String ticket, String browser, String expectedUserId);
}
