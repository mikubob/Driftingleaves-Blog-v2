package com.xuan.websocket;

import com.xuan.config.RateLimitConfiguration;
import com.xuan.constant.ErrorCodeConstant;
import com.xuan.constant.HttpConstant;
import com.xuan.constant.MessageConstant;
import com.xuan.exception.BusinessException;
import com.xuan.properties.AuthProperties;
import com.xuan.properties.PublicSiteProperties;
import com.xuan.result.Result;
import com.xuan.utils.IpUtils;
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
import java.util.Map;

/**
 * 在线统计 WebSocket 握手拦截器 - 负责校验升级请求合规性、站点 Origin 隔离与握手频率限制
 * 仅允许标准无查询串的 WebSocket 升级请求接入指定站点端点，绝不从握手 Cookie、Authorization 或子协议头中建立登录身份（真实身份由连接建立后的首帧一次性票据确认）。
 */
@Component
@RequiredArgsConstructor
public class OnlineHandshakeInterceptor implements HandshakeInterceptor {

    /**
     * 握手属性键：保存已校验通过的请求 Origin，供首帧 join 核对票据来源
     */
    public static final String ORIGIN_ATTRIBUTE = "onlineOrigin";

    /**
     * 握手属性键：保存握手路径解析出的站点编码，供首帧 join 核对票据站点
     */
    public static final String SITE_ATTRIBUTE = "onlineSite";

    /**
     * 认证安全配置，提供受信任代理白名单以解析客户端真实 IP
     */
    private final AuthProperties authProperties;

    /**
     * 公开站点域名配置，用于核对各站点对应的受信任 Origin
     */
    private final PublicSiteProperties publicSiteProperties;

    /**
     * 限流配置组件，用于执行 WebSocket 握手频控
     */
    private final RateLimitConfiguration rateLimits;

    /**
     * JSON 序列化器，用于在握手被拒绝时写出统一错误响应体
     */
    private final JsonMapper jsonMapper;

    /**
     * WebSocket 握手前置校验
     * 依次检查升级协议头、禁止携带额外凭据、匹配对应站点 Origin 并执行握手限流，通过后将站点与来源写入会话属性。
     *
     * @param request 当前 HTTP 升级请求
     * @param response 当前 HTTP 升级响应
     * @param handler 在线统计 WebSocket 处理器
     * @param attributes 传递给已建立 WebSocket 会话的属性映射
     * @return 允许升级建立连接返回 true，拒绝握手返回 false
     * @throws Exception 写出拒绝响应体发生异常时抛出
     */
    @Override
    public boolean beforeHandshake(ServerHttpRequest request, ServerHttpResponse response,
            WebSocketHandler handler, Map<String, Object> attributes) throws Exception {
        try {
            // 1. 核对标准 WebSocket 升级请求，拒绝查询参数、Authorization 或子协议头透传凭据
            HttpHeaders headers = request.getHeaders();
            if (request.getURI().getRawQuery() != null || !"websocket".equalsIgnoreCase(headers.getUpgrade())
                    || !headers.getConnection().stream().anyMatch("upgrade"::equalsIgnoreCase)
                    || headers.containsHeader("Authorization") || headers.containsHeader("Sec-WebSocket-Protocol")) {
                throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCodeConstant.VALIDATION_ERROR, MessageConstant.INVALID_WEBSOCKET_HANDSHAKE);
            }

            // 2. 从请求路径提取站点编码，并严格核对 Origin 头与该站点配置来源完全一致
            HttpServletRequest servlet = ((ServletServerHttpRequest) request).getServletRequest();
            String site = servlet.getServletPath().split("/")[1];
            String origin = headers.getOrigin();
            if (!publicSiteProperties.origin(site).equals(origin)) {
                throw new BusinessException(HttpStatus.FORBIDDEN.value(), ErrorCodeConstant.FORBIDDEN, MessageConstant.ONLINE_ORIGIN_FORBIDDEN);
            }

            // 3. 按客户端真实 IP 执行握手限流，通过后保存来源与站点属性供 join 阶段核验票据
            String ip = IpUtils.clientIp(servlet, authProperties.getTrustedProxies());
            rateLimits.handshake(ip);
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
     * 向被拒绝的握手响应写出统一 JSON 错误体与安全响应头
     * 命中握手限流时自动补充 Retry-After 响应头。
     *
     * @param response 当前 HTTP 响应
     * @param error 拒绝握手对应的业务异常
     * @throws Exception 写入响应输出流发生异常时抛出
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
     * 握手结束回调
     * 握手阶段尚未登记在线成员，因此无论成功或失败均无需在此调整在线统计人数。
     *
     * @param request 当前 HTTP 请求
     * @param response 当前 HTTP 响应
     * @param handler 在线连接处理器
     * @param exception 握手阶段发生的异常，正常完成时为 null
     */
    @Override
    public void afterHandshake(ServerHttpRequest request, ServerHttpResponse response,
            WebSocketHandler handler, Exception exception) {
        // 尚未登记在线成员，无须在握手阶段回收人数。
    }
}
