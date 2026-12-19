package com.xuan.service.impl;

import com.xuan.constant.ErrorCodeConstant;
import com.xuan.constant.MessageConstant;
import com.xuan.dto.OnlineTicketCreateDTO;
import com.xuan.exception.BusinessException;
import com.xuan.integration.OnlineTicketStore;
import com.xuan.integration.RedisRateLimiter;
import com.xuan.integration.SessionManager;
import com.xuan.model.OnlineBinding;
import com.xuan.properties.AuthProperties;
import com.xuan.properties.PublicSiteProperties;
import com.xuan.service.IOnlineService;
import com.xuan.service.IUserService;
import com.xuan.utils.IpUtils;
import com.xuan.utils.SitePathUtils;
import com.xuan.utils.TokenUtils;
import com.xuan.vo.OnlineTicketVO;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.util.List;

/**
 * 签发在线统计票据，不写入访客记录、页面访问量或文章阅读量。
 */
@Service
@RequiredArgsConstructor
public class OnlineServiceImpl implements IOnlineService {
    private final PublicSiteProperties publicSiteProperties;
    private final AuthProperties authProperties;
    private final RedisRateLimiter redisRateLimiter;
    private final SessionManager sessionManager;
    private final IUserService userService;
    private final OnlineTicketStore onlineTicketStore;
    private final JsonMapper jsonMapper;
    private final Clock clock;

    /**
     * 校验站点归属并解析客户端 IP，再生成一次性在线统计票据。
     *
     * @param expectedSiteCode 接口所属端站点编码
     * @param request 票据创建参数
     * @param origin 请求来源
     * @param httpRequest 当前 HTTP 请求
     * @return 在线统计票据
     */
    @Override
    public OnlineTicketVO issueForSite(String expectedSiteCode, OnlineTicketCreateDTO request, String origin,
            HttpServletRequest httpRequest) {
        // 1. 拒绝通过当前端的接口为其他站点申请票据。
        if (!expectedSiteCode.equals(request.getSiteCode())) {
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(),
                    ErrorCodeConstant.VALIDATION_ERROR, MessageConstant.SITE_MISMATCH);
        }

        // 2. 根据可信代理配置解析客户端 IP，供签票时限流。
        String clientIp = IpUtils.clientIp(httpRequest, authProperties.getTrustedProxies());
        return issue(request, origin, clientIp);
    }

    /**
     * 校验来源和登录状态，按 IP 和浏览器限流后签发一次性票据。
     *
     * @param request 在线统计请求参数
     * @param origin 请求来源
     * @param ip 可信客户端 IP
     * @return 一次性在线统计票据
     */
    @Override
    public OnlineTicketVO issue(OnlineTicketCreateDTO request, String origin, String ip) {
        // 1. 校验页面路径与所属站点来源是否匹配。
        if (request.getPagePath().contains("?") || request.getPagePath().contains("#")) {
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(),
                    ErrorCodeConstant.VALIDATION_ERROR, MessageConstant.ONLINE_PATH_WITH_QUERY_OR_FRAGMENT);
        }
        publicSiteProperties.requireSite(request.getSiteCode(), origin,
                SitePathUtils.path(request.getPagePath()));

        // 2. 已登录时校验当前会话并记录 Token 摘要与剩余有效期。
        String token = sessionManager.currentToken();
        Long userId = null;
        String tokenHash = null;
        long expiresAt = 0;
        if (token != null) {
            userId = userService.requireCurrent();
            sessionManager.requireActive(token, userId);
            long remaining = sessionManager.remainingSeconds(token);
            if (remaining <= 0) {
                throw new BusinessException(HttpStatus.UNAUTHORIZED.value(),
                        ErrorCodeConstant.UNAUTHENTICATED, MessageConstant.LOGIN_REQUIRED);
            }
            tokenHash = TokenUtils.digest(token);
            expiresAt = clock.millis() + remaining * 1000;
        }

        // 3. 将站点、浏览器和可选的登录信息保存在同一张票据中。
        OnlineBinding binding = OnlineBinding.builder()
                .siteCode(request.getSiteCode())
                .origin(origin)
                .fingerprint(request.getFingerprint())
                .browserId(request.getBrowserId())
                .userId(userId)
                .tokenHash(tokenHash)
                .expiresAt(expiresAt)
                .build();

        // 4. 分别限制同一 IP 和同一浏览器的申请次数。
        String prefix = authProperties.getRedisPrefix() + "rate:online:ticket:";
        redisRateLimiter.hit(List.of(
                        prefix + "ip:" + TokenUtils.digest(ip),
                        prefix + "browser:" + TokenUtils.digest(binding.browserKey())),
                60, List.of(120, 30));

        // 5. 限流通过后签发 30 秒有效的一次性票据。
        return OnlineTicketVO.builder()
                .ticket(onlineTicketStore.issue(
                        jsonMapper.writeValueAsString(binding)))
                .expiresIn(30)
                .build();
    }
}
