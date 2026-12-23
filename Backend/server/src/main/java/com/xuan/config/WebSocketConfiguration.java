package com.xuan.config;

import com.xuan.properties.PublicSiteProperties;
import com.xuan.websocket.OnlineHandshakeInterceptor;
import com.xuan.websocket.OnlineWebSocketHandler;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;

import java.util.List;

/**
 * WebSocket 在线统计配置类 - 负责注册多站点实时在线人数推送端点与握手拦截器
 * 为 Home、Blog、Cv 三个公开站点分别注册专属 WebSocket 路径（沿用全局上下文前缀），并严格绑定各自允许的 Origin 来源。
 */
@Configuration
@EnableWebSocket
@RequiredArgsConstructor
public class WebSocketConfiguration implements WebSocketConfigurer {

    /**
     * 在线统计 WebSocket 消息与生命周期处理器
     */
    private final OnlineWebSocketHandler onlineWebSocketHandler;

    /**
     * 在线统计握手校验拦截器，负责票据兑换与限流检查
     */
    private final OnlineHandshakeInterceptor onlineHandshakeInterceptor;

    /**
     * 公开站点域名配置，用于限制各端点允许的握手 Origin
     */
    private final PublicSiteProperties publicSiteProperties;

    /**
     * 注册主页、博客与简历三个站点的在线统计 WebSocket 端点
     *
     * @param registry Spring WebSocket 处理器注册表
     */
    @Override
    public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
        for (String site : List.of("home", "blog", "cv")) {
            registry.addHandler(onlineWebSocketHandler, "/" + site + "/ws/online").addInterceptors(onlineHandshakeInterceptor)
                    .setAllowedOrigins(publicSiteProperties.origin(site));
        }
    }
}
