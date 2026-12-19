package com.xuan.websocket;

import com.xuan.constant.ErrorCodeConstant;
import com.xuan.constant.HttpConstant;
import com.xuan.constant.MessageConstant;
import com.xuan.exception.BusinessException;
import com.xuan.integration.RedisRateLimiter;
import com.xuan.properties.AuthProperties;
import com.xuan.properties.PublicSiteProperties;
import com.xuan.result.Result;
import com.xuan.utils.IpUtils;
import com.xuan.utils.TokenUtils;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.server.HandshakeInterceptor;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

/**
 * 校验在线统计的 WebSocket 握手，只开放指定地址，不从 Cookie 或请求头获取登录身份。
 */
@Component
@RequiredArgsConstructor
public class OnlineHandshakeInterceptor implements HandshakeInterceptor {
    /** 握手通过后供加入时核对票据的来源和站点。 */
    public static final String ORIGIN_ATTRIBUTE = "onlineOrigin";
    public static final String SITE_ATTRIBUTE = "onlineSite";

    private final AuthProperties authProperties;
    private final PublicSiteProperties publicSiteProperties;
    private final RedisRateLimiter redisRateLimiter;
    private final JsonMapper jsonMapper;

    /**
     * 检查握手参数、来源和请求频率，通过后保存站点信息。
     *
     * @param request 当前 HTTP 请求
     * @param response 当前 HTTP 响应
     * @param handler 在线连接处理器
     * @param attributes 传递给连接的握手属性
     * @return 是否允许建立连接
     */
    @Override
    public boolean beforeHandshake(ServerHttpRequest request, ServerHttpResponse response,
            WebSocketHandler handler, Map<String, Object> attributes) throws Exception {
        try {
            // 1. 核对升级请求并排除额外凭据
            HttpHeaders headers = request.getHeaders();
            if (request.getURI().getRawQuery() != null || !"websocket".equalsIgnoreCase(headers.getUpgrade())
                    || !headers.getConnection().stream().anyMatch("upgrade"::equalsIgnoreCase)
                    || headers.containsHeader("Authorization") || headers.containsHeader("Sec-WebSocket-Protocol")) {
                throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCodeConstant.VALIDATION_ERROR, MessageConstant.INVALID_WEBSOCKET_HANDSHAKE);
            }
            // 2. 按握手路径核对站点来源
            HttpServletRequest servlet = ((ServletServerHttpRequest) request).getServletRequest();
            String site = servlet.getServletPath().split("/")[1];
            String origin = headers.getOrigin();
            if (!publicSiteProperties.origin(site).equals(origin)) {
                throw new BusinessException(HttpStatus.FORBIDDEN.value(), ErrorCodeConstant.FORBIDDEN, MessageConstant.ONLINE_ORIGIN_FORBIDDEN);
            }
            // 3. 按客户端地址限流并保存握手信息
            String ip = IpUtils.clientIp(servlet, authProperties.getTrustedProxies());
            redisRateLimiter.hit(List.of(authProperties.getRedisPrefix() + "rate:online:handshake:" + TokenUtils.digest(ip)), 60, 120);
            attributes.put(ORIGIN_ATTRIBUTE, origin);
            attributes.put(SITE_ATTRIBUTE, site);
            return true;
        } catch (BusinessException error) {
            reject(response, error);
            return false;
        } catch (RuntimeException error) {
            reject(response, new BusinessException(HttpStatus.SERVICE_UNAVAILABLE.value(), ErrorCodeConstant.SERVICE_UNAVAILABLE, MessageConstant.ONLINE_UNAVAILABLE));
            return false;
        }
    }

    /**
     * 返回握手失败结果，触发限流时附上等待秒数。
     */
    private void reject(ServerHttpResponse response, BusinessException error) throws Exception {
        response.setStatusCode(HttpStatusCode.valueOf(error.getStatus()));
        response.getHeaders().setContentType(MediaType.APPLICATION_JSON);
        response.getHeaders().setCacheControl(HttpConstant.CACHE_NO_STORE);
        if (error.getRetryAfter() != null) {
            response.getHeaders().set(HttpConstant.HEADER_RETRY_AFTER, error.getRetryAfter().toString());
        }
        response.getBody().write(jsonMapper.writeValueAsString(Result.error(error.getCode(), error.getMessage()))
                .getBytes(StandardCharsets.UTF_8));
    }

    /**
     * 握手结束时不调整在线人数，连接尚未加入统计。
     *
     * @param request 当前 HTTP 请求
     * @param response 当前 HTTP 响应
     * @param handler 在线连接处理器
     * @param exception 握手异常，成功时为 null
     */
    @Override
    public void afterHandshake(ServerHttpRequest request, ServerHttpResponse response,
            WebSocketHandler handler, Exception exception) {
        // 尚未登记在线成员，无须在握手失败时回收人数。
    }
}
