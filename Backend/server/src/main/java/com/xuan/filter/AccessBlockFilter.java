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

/** 在读取请求体和执行业务前检查客户端 IP 封禁。 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 15)
@RequiredArgsConstructor
public class AccessBlockFilter extends OncePerRequestFilter {

    private final RateLimitConfiguration rateLimits;
    private final IpBlockService ipBlockService;
    private final AuthProperties authProperties;
    private final JsonMapper jsonMapper;
    private final Clock clock;

    /** 跳过 OPTIONS 预检，其他请求都检查封禁，包括公开查询和 WebSocket 握手。 */
    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return "OPTIONS".equals(request.getMethod());
    }

    /** 检查 IP 封禁，被封禁或封禁检查失败时返回统一错误，不继续执行业务。 */
    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        response.setHeader(HttpConstant.HEADER_CACHE_CONTROL, HttpConstant.CACHE_NO_STORE);
        response.setHeader(HttpConstant.HEADER_REFERRER_POLICY, HttpConstant.REFERRER_NO_REFERRER);
        try {
            // 先按可信客户端地址检查限流
            String ip = IpUtils.clientIp(request, authProperties.getTrustedProxies());
            rateLimits.checkBlocked(ip);
            // 后台保留解封入口，其他请求核对封禁期限。
            if (!request.getServletPath().startsWith("/admin/")) {
                IpBlockService.IpBlockState state = ipBlockService.getState(TokenUtils.digest(ip), ip);
                if (state.isActiveAt(clock.millis())) {
                    throw new BusinessException(HttpStatus.FORBIDDEN.value(), ErrorCodeConstant.ACCESS_BLOCKED, MessageConstant.IP_BLOCKED);
                }
            }
        } catch (DataAccessException exception) {
            writeError(response, new BusinessException(HttpStatus.SERVICE_UNAVAILABLE.value(),
                    ErrorCodeConstant.SERVICE_UNAVAILABLE, MessageConstant.REQUEST_PROTECTION_UNAVAILABLE));
            return;
        } catch (BusinessException exception) {
            writeError(response, exception);
            return;
        }
        chain.doFilter(request, response);
    }

    /** 按业务异常设置状态、响应头和 JSON 错误信息。 */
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
