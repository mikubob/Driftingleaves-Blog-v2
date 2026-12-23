package com.xuan.service.impl;

import com.xuan.config.RateLimitConfiguration;
import com.xuan.constant.ErrorCodeConstant;
import com.xuan.constant.MessageConstant;
import com.xuan.constant.StatusConstant;
import com.xuan.dto.OnlineTicketCreateDTO;
import com.xuan.entity.SysUser;
import com.xuan.exception.BusinessException;
import com.xuan.mapper.UserMapper;
import com.xuan.properties.AuthProperties;
import com.xuan.properties.PublicSiteProperties;
import com.xuan.service.IOnlineService;
import com.xuan.service.IUserService;
import com.xuan.utils.IpUtils;
import com.xuan.utils.SessionUtils;
import com.xuan.utils.SitePathUtils;
import com.xuan.utils.TokenUtils;
import com.xuan.vo.OnlineTicketVO;
import com.xuan.websocket.OnlineBinding;
import com.xuan.websocket.OnlineTicketStore;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;

/**
 * 在线统计服务实现类
 * 按站点签发和核销连接票据，连接期间复核会话，在线心跳不计入页面浏览量。
 */
@Service
@RequiredArgsConstructor
public class OnlineServiceImpl implements IOnlineService {

    /**
     * 公开站点配置属性，用于校验站点编码、来源域名与页面路径归属
     */
    private final PublicSiteProperties publicSiteProperties;

    /**
     * 认证配置属性，用于读取可信代理列表以解析真实客户端 IP
     */
    private final AuthProperties authProperties;

    /**
     * 限流配置组件，用于对同一 IP 和同一浏览器的票据签发频率进行限流
     */
    private final RateLimitConfiguration rateLimits;

    /**
     * 会话工具类，用于读取当前 Token、校验会话活跃状态与剩余有效期
     */
    private final SessionUtils sessionUtils;

    /**
     * 用户服务，用于获取并校验当前登录账号 ID
     */
    private final IUserService userService;

    /**
     * 在线票据存储组件，用于签发、读取和原子消费一次性在线票据
     */
    private final OnlineTicketStore onlineTicketStore;

    /**
     * JSON 序列化工具，用于编解码在线票据绑定的上下文信息
     */
    private final JsonMapper jsonMapper;

    /**
     * 系统时钟，用于计算会话在票据中的绝对过期时间戳
     */
    private final Clock clock;

    /**
     * 用户数据访问层，用于在核销票据与保活复核时检查账号是否存在及启用
     */
    private final UserMapper userMapper;

    /**
     * 校验接口所属站点归属并解析客户端 IP，再生成一次性在线统计票据
     *
     * @param expectedSiteCode 当前接口所属的站点编码
     * @param request 票据创建参数
     * @param origin 请求来源
     * @param httpRequest 当前 HTTP 请求
     * @return 一次性在线统计票据及有效期
     */
    @Override
    public OnlineTicketVO issueForSite(String expectedSiteCode, OnlineTicketCreateDTO request, String origin,
            HttpServletRequest httpRequest) {
        // 1. 校验请求站点编码与接口所属端一致，拒绝跨端代签票据
        if (!expectedSiteCode.equals(request.getSiteCode())) {
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(),
                    ErrorCodeConstant.VALIDATION_ERROR, MessageConstant.SITE_MISMATCH);
        }

        // 2. 结合可信代理配置提取客户端真实 IP，交由核心签发流程处理
        String clientIp = IpUtils.clientIp(httpRequest, authProperties.getTrustedProxies());
        return issue(request, origin, clientIp);
    }

    /**
     * 校验请求来源、页面路径与登录会话状态，按 IP 和浏览器限流后签发一次性在线票据
     *
     * @param request 在线统计票据请求参数
     * @param origin 请求来源
     * @param ip 可信客户端 IP
     * @return 30 秒有效的一次性在线统计票据
     */
    @Override
    public OnlineTicketVO issue(OnlineTicketCreateDTO request, String origin, String ip) {
        // 1. 校验页面路径不包含查询串或锚点，并确认页面路径与站点来源匹配
        if (request.getPagePath().contains("?") || request.getPagePath().contains("#")) {
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(),
                    ErrorCodeConstant.VALIDATION_ERROR, MessageConstant.ONLINE_PATH_WITH_QUERY_OR_FRAGMENT);
        }
        publicSiteProperties.requireSite(request.getSiteCode(), origin,
                SitePathUtils.path(request.getPagePath()));

        // 2. 已登录时校验当前会话活跃度与剩余有效期，提取 Token 摘要与过期时间戳
        String token = sessionUtils.currentToken();
        Long userId = null;
        String tokenHash = null;
        long expiresAt = 0;
        if (token != null) {
            userId = userService.requireCurrent();
            sessionUtils.requireActive(token, userId);
            long remaining = sessionUtils.remainingSeconds(token);
            if (remaining <= 0) {
                throw new BusinessException(HttpStatus.UNAUTHORIZED.value(),
                        ErrorCodeConstant.UNAUTHENTICATED, MessageConstant.LOGIN_REQUIRED);
            }
            tokenHash = TokenUtils.digest(token);
            expiresAt = clock.millis() + remaining * 1000;
        }

        // 3. 组装站点、浏览器标识与可选登录身份的在线绑定信息
        OnlineBinding binding = OnlineBinding.builder()
                .siteCode(request.getSiteCode())
                .origin(origin)
                .fingerprint(request.getFingerprint())
                .browserId(request.getBrowserId())
                .userId(userId)
                .tokenHash(tokenHash)
                .expiresAt(expiresAt)
                .build();

        // 4. 分别按客户端 IP 和浏览器标识执行票据签发限流
        rateLimits.onlineTicket(ip, binding.browserKey());

        // 5. 限流通过后签发 30 秒有效的一次性票据并返回
        return OnlineTicketVO.builder()
                .ticket(onlineTicketStore.issue(
                        jsonMapper.writeValueAsString(binding)))
                .expiresIn(30)
                .build();
    }

    /**
     * 在 WebSocket 握手阶段校验并一次性消费在线统计票据
     * 仅在站点编码、请求来源与绑定身份均有效时才消费票据，防止不匹配请求误消耗有效票据
     *
     * @param ticket 待核销的一次性票据
     * @param site 当前握手端站点编码
     * @param origin 当前握手请求来源
     * @return 校验通过的在线绑定上下文
     */
    @Override
    public OnlineBinding consume(String ticket, String site, String origin) {
        // 1. 读取票据载荷并反序列化为在线绑定对象
        String value = onlineTicketStore.read(ticket);
        OnlineBinding binding = jsonMapper.readValue(value, OnlineBinding.class);

        // 2. 校验握手站点与来源是否与签发记录一致
        if (!binding.getSiteCode().equals(site) || !binding.getOrigin().equals(origin)) {
            throw OnlineTicketStore.invalid();
        }

        // 3. 核验绑定用户的会话与账号状态依然有效
        requireActive(binding);

        // 4. 全部校验通过后原子消费票据并返回绑定结果
        onlineTicketStore.consume(ticket, value);
        return binding;
    }

    /**
     * 复核已绑定登录用户的原会话与账号启用状态
     * 账号停用或原会话失效时直接拒绝，禁止降级为匿名访客继续保持在线
     *
     * @param binding 在线连接绑定信息
     */
    @Override
    public void requireActive(OnlineBinding binding) {
        // 1. 匿名访客连接无登录账号，直接放行
        Long id = binding.getUserId();
        if (id == null) {
            return;
        }

        // 2. 校验签发票据时的原会话是否仍处于活跃且未过期状态
        sessionUtils.requireOriginalActive(id, binding.getTokenHash(), binding.getExpiresAt());

        // 3. 回查用户表确认账号存在且未被停用
        SysUser user = userMapper.selectById(id);
        if (user == null) {
            throw new BusinessException(401, ErrorCodeConstant.UNAUTHENTICATED, MessageConstant.LOGIN_REQUIRED);
        }
        if (user.getStatus() != StatusConstant.ENABLED) {
            throw new BusinessException(403, ErrorCodeConstant.ACCOUNT_DISABLED, MessageConstant.ACCOUNT_DISABLED);
        }
    }
}
