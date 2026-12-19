package com.xuan.security;

import com.xuan.cache.IpBlockCache;
import com.xuan.constant.ErrorCodeConstant;
import com.xuan.constant.HttpConstant;
import com.xuan.constant.MessageConstant;
import com.xuan.exception.BusinessException;
import com.xuan.integration.NotFoundRateLimiter;
import com.xuan.properties.AuthProperties;
import com.xuan.result.Result;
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
 * 在读取请求体和执行业务前检查客户端 IP 封禁。
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 15)
@RequiredArgsConstructor
public class AccessBlockFilter extends OncePerRequestFilter {

    private final NotFoundRateLimiter notFoundRateLimiter;
    private final IpBlockCache ipBlockCache;
    private final AuthProperties authProperties;
    private final JsonMapper jsonMapper;
    private final Clock clock;

    /**
     * 跳过 OPTIONS 预检，其他请求都检查封禁，包括公开查询和 WebSocket 握手。
     *
     * @param request 当前 HTTP 请求
     * @return 是否跳过封禁检查
     */
    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return "OPTIONS".equals(request.getMethod());
    }

    /**
     * 检查 IP 封禁，被封禁或封禁检查失败时返回统一错误，不继续执行业务。
     *
     * @param request 当前 HTTP 请求
     * @param response 当前 HTTP 响应
     * @param chain 后续过滤器链
     */
    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        try {
            // 1. 先按可信客户端地址检查限流
            String ip = IpUtils.clientIp(request, authProperties.getTrustedProxies());
            notFoundRateLimiter.check(ip);
            // 2. 后台保留解封入口，其他请求核对封禁期限。
            if (!request.getServletPath().startsWith("/admin/")) {
                IpBlockCache.IpBlockState state = ipBlockCache.getState(TokenUtils.digest(ip), ip);
                if (state.isActiveAt(clock.millis())) {
                    throw new BusinessException(HttpStatus.FORBIDDEN.value(), ErrorCodeConstant.ACCESS_BLOCKED, MessageConstant.IP_BLOCKED);
                }
            }
        } catch (DataAccessException exception) {
            reject(response, new BusinessException(HttpStatus.SERVICE_UNAVAILABLE.value(),
                    ErrorCodeConstant.SERVICE_UNAVAILABLE, MessageConstant.REQUEST_PROTECTION_UNAVAILABLE));
            return;
        } catch (BusinessException exception) {
            reject(response, exception);
            return;
        }
        chain.doFilter(request, response);
    }

    /**
     * 返回封禁或检查失败的统一 JSON，只有自动封禁带重试时间。
     */
    private void reject(HttpServletResponse response, BusinessException exception) throws IOException {
        response.setStatus(exception.getStatus());
        response.setContentType(HttpConstant.APPLICATION_JSON_UTF8);
        response.setHeader(HttpConstant.HEADER_CACHE_CONTROL, HttpConstant.CACHE_NO_STORE);
        response.setHeader(HttpConstant.HEADER_REFERRER_POLICY, HttpConstant.REFERRER_NO_REFERRER);
        if (exception.getRetryAfter() != null) {
            response.setHeader(HttpConstant.HEADER_RETRY_AFTER, exception.getRetryAfter().toString());
        }
        response.getWriter().write(jsonMapper.writeValueAsString(
                Result.error(exception.getCode(), exception.getMessage())));
    }
}
