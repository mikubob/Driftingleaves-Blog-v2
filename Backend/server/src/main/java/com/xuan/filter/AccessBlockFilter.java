package com.xuan.filter;

import com.xuan.config.RateLimitConfiguration;
import com.xuan.constant.ErrorCodeConstant;
import com.xuan.constant.HttpConstant;
import com.xuan.constant.MessageConstant;
import com.xuan.exception.BusinessException;
import com.xuan.properties.AuthProperties;
import com.xuan.result.Result;
import com.xuan.service.impl.IpBlockService;
import com.xuan.utils.IpUtils;
import com.xuan.utils.TokenUtils;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.time.Clock;

/**
 * 访问封禁过滤器 - 在读取请求体与进入 MVC 业务前拦截已封禁客户端 IP
 * 执行优先级紧随 CORS 过滤器之后（HIGHEST_PRECEDENCE + 15），统一附加安全响应头，同时核对高频 404 自动封禁与后台人工 IP 封禁，并保留管理端解封逃生通道。
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 15)
@RequiredArgsConstructor
public class AccessBlockFilter extends OncePerRequestFilter {

    /**
     * 限流与 404 自动封禁检查组件
     */
    private final RateLimitConfiguration rateLimits;

    /**
     * 人工 IP 黑名单状态查询服务
     */
    private final IpBlockService ipBlockService;

    /**
     * 认证配置属性，提供受信任代理网段白名单
     */
    private final AuthProperties authProperties;

    /**
     * JSON 序列化器，用于在过滤器阶段直接写出统一错误响应
     */
    private final JsonMapper jsonMapper;

    /**
     * 全局 UTC 时钟，用于比对人工封禁截止时间
     */
    private final Clock clock;

    /**
     * 决定当前请求是否跳过封禁过滤
     * 仅放行浏览器 OPTIONS 预检请求，其余所有请求（含公开查询与 WebSocket 握手）均需通过封禁校验。
     *
     * @param request 当前 HTTP 请求
     * @return 为 OPTIONS 预检返回 true，否则返回 false
     */
    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return "OPTIONS".equals(request.getMethod());
    }

    /**
     * 执行客户端 IP 封禁拦截主流程
     * 命中封禁或防护组件异常时直接写出统一 JSON 错误并终止过滤链，不继续向下游透传。
     *
     * @param request 当前 HTTP 请求
     * @param response 当前 HTTP 响应
     * @param chain Servlet 过滤器链
     * @throws ServletException 下游链路抛出 Servlet 异常时抛出
     * @throws IOException 写出错误响应或执行下游链路发生 IO 异常时抛出
     */
    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        // 1. 统一设置禁止缓存与禁止 Referer 泄露的基础安全响应头
        response.setHeader(HttpConstant.HEADER_CACHE_CONTROL, HttpConstant.CACHE_NO_STORE);
        response.setHeader(HttpConstant.HEADER_REFERRER_POLICY, HttpConstant.REFERRER_NO_REFERRER);

        try {
            // 2. 解析可信客户端真实 IP，先核对 Redis 中的 404 自动封禁状态
            String ip = IpUtils.clientIp(request, authProperties.getTrustedProxies());
            rateLimits.checkBlocked(ip);

            // 3. 非管理端路径额外核对后台人工 IP 封禁状态（/admin/ 保留管理员解封入口）
            if (!request.getServletPath().startsWith("/admin/")) {
                IpBlockService.IpBlockState state = ipBlockService.getState(TokenUtils.digest(ip), ip);
                if (state.isActiveAt(clock.millis())) {
                    throw new BusinessException(HttpStatus.FORBIDDEN.value(), ErrorCodeConstant.ACCESS_BLOCKED, MessageConstant.IP_BLOCKED);
                }
            }
        } catch (DataAccessException exception) {
            // 4. 数据库或 Redis 不可用时采取快速失败策略，返回 503 防止防护绕过
            writeError(response, new BusinessException(HttpStatus.SERVICE_UNAVAILABLE.value(),
                    ErrorCodeConstant.SERVICE_UNAVAILABLE, MessageConstant.REQUEST_PROTECTION_UNAVAILABLE));
            return;
        } catch (BusinessException exception) {
            writeError(response, exception);
            return;
        }

        // 5. 校验通过，放行至后续过滤器和控制器
        chain.doFilter(request, response);
    }

    /**
     * 将业务异常直接序列化为统一 JSON 错误响应写回客户端
     *
     * @param response 当前 HTTP 响应
     * @param exception 需要输出的业务异常
     * @throws IOException 写入响应体发生 IO 异常时抛出
     */
    private void writeError(HttpServletResponse response, BusinessException exception) throws IOException {
        response.setStatus(exception.getStatus());
        response.setContentType(HttpConstant.APPLICATION_JSON_UTF8);
        if (exception.getRetryAfter() != null) {
            response.setHeader(HttpConstant.HEADER_RETRY_AFTER, exception.getRetryAfter().toString());
        }
        response.getWriter().write(jsonMapper.writeValueAsString(
                Result.error(exception.getCode(), exception.getMessage())));
    }
}
