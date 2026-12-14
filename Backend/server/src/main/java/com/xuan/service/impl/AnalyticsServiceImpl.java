package com.xuan.service.impl;

import com.xuan.constant.ArticleMessages;
import com.xuan.constant.ErrorCode;
import com.xuan.constant.TrafficMessages;
import com.xuan.constant.VisitorBlockStatus;
import com.xuan.dto.PageViewCreateDTO;
import com.xuan.entity.BlogPageView;
import com.xuan.entity.BlogVisitor;
import com.xuan.exception.BusinessException;
import com.xuan.location.IpLocationResolver;
import com.xuan.mapper.ArticleMapper;
import com.xuan.mapper.PageViewMapper;
import com.xuan.mapper.UserMapper;
import com.xuan.mapper.VisitorMapper;
import com.xuan.model.ArticleRow;
import com.xuan.properties.AuthProperties;
import com.xuan.properties.PublicSiteProperties;
import com.xuan.ratelimit.AuthRateLimiter;
import com.xuan.service.IAnalyticsService;
import com.xuan.service.IUserService;
import com.xuan.session.SessionManager;
import com.xuan.utils.IpUtils;
import com.xuan.utils.SitePathUtils;
import com.xuan.vo.TrackingResultVO;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;

/**
 * 访问采集服务实现类，校验站点来源和文章可见性。
 * 在同一事务内更新访客资料并写入浏览明细，等待行锁后重新检查登录会话。
 */
@Service
@RequiredArgsConstructor
public class AnalyticsServiceImpl implements IAnalyticsService {

    private final PublicSiteProperties publicSiteProperties;
    private final AuthProperties authProperties;
    private final VisitorMapper visitorMapper;
    private final PageViewMapper pageViewMapper;
    private final ArticleMapper articleMapper;
    private final UserMapper userMapper;
    private final IUserService userService;
    private final SessionManager sessionManager;
    private final IpLocationResolver ipLocationResolver;
    private final Clock clock;
    private final AuthRateLimiter authRateLimiter;
    private final ObjectProvider<IAnalyticsService> self;

    /**
     * 校验站点归属并解析客户端信息，再通过代理调用事务方法保存访问记录。
     *
     * @param expectedSiteCode 接口所属端站点编码
     * @param request 访问记录参数
     * @param origin 请求来源
     * @param httpRequest 当前 HTTP 请求
     * @return 采集结果
     */
    @Override
    public TrackingResultVO trackSite(String expectedSiteCode, PageViewCreateDTO request, String origin,
            HttpServletRequest httpRequest) {
        // 1. 确认上报的站点与当前接口一致。
        if (!expectedSiteCode.equals(request.getSiteCode())) {
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCode.VALIDATION_ERROR,
                    TrafficMessages.SITE_MISMATCH);
        }

        // 2. 从请求中提取客户端信息，通过 Spring 代理进入采集事务。
        String clientIp = IpUtils.clientIp(httpRequest, authProperties.getTrustedProxies());
        String userAgent = httpRequest.getHeader("User-Agent");
        IAnalyticsService analyticsService = self.getObject();
        return analyticsService.track(request, origin, clientIp, userAgent);
    }

    /**
     * 记录一次站点访问，文章路径不匹配或访客封禁仍有效时拒绝采集。
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public TrackingResultVO track(PageViewCreateDTO request, String origin, String ip, String userAgent) {
        // 1. 核验站点来源和路径并检查限流。登录用户拿到共享锁后再核对会话。
        String path = SitePathUtils.path(request.getPagePath());
        publicSiteProperties.requireSite(request.getSiteCode(), origin, path);
        String referer = SitePathUtils.referer(request.getReferer());
        Long actor = current();
        authRateLimiter.analytics(ip, request.getFingerprint(), actor);
        if (actor != null) {
            userMapper.lockSharedById(actor);
            current();
        }

        // 2. 锁住公开文章后再保存明细，防止校验通过后文章被删除。
        Long articleId = null;
        String prefix = "blog".equals(request.getSiteCode())
                ? publicSiteProperties.base("blog").getPath() + "/articles/"
                : "";
        if ("blog".equals(request.getSiteCode()) && path.startsWith(prefix)) {
            String slug = path.substring(prefix.length());
            ArticleRow article = articleMapper.lockPublicArticleForTracking(slug, now());
            if (article == null) {
                throw new BusinessException(HttpStatus.NOT_FOUND.value(), ErrorCode.NOT_FOUND,
                        ArticleMessages.ARTICLE_NOT_FOUND);
            }
            if (!path.equals(publicSiteProperties.base("blog").getPath() + "/articles/" + article.getSlug())
                    || request.getArticleId() != null && !request.getArticleId().equals(article.getArticleId())) {
                throw invalid();
            }
            articleId = article.getArticleId();
        } else if (request.getArticleId() != null) {
            throw invalid();
        }

        // 3. 锁住访客记录后复核会话，清理过期封禁。入口已按 IP 检查新封禁，这里还要检查旧记录。
        LocalDateTime at = now();
        visitorMapper.ensure(request.getFingerprint(), at);
        BlogVisitor visitor = visitorMapper.lockFingerprint(request.getFingerprint());
        current();
        if (Integer.valueOf(VisitorBlockStatus.BLOCKED).equals(visitor.getIsBlocked())
                && visitor.getBlockedUntil() != null
                && !visitor.getBlockedUntil().isAfter(at)) {
            visitor.setIsBlocked(VisitorBlockStatus.NORMAL);
            visitor.setBlockedUntil(null);
            visitor.setBlockedIpAddress(null);
            visitorMapper.restriction(visitor);
        } else if (visitor.getBlockedIpAddress() == null
                && Integer.valueOf(VisitorBlockStatus.BLOCKED).equals(visitor.getIsBlocked())
                && (visitor.getBlockedUntil() == null || visitor.getBlockedUntil().isAfter(at))) {
            throw new BusinessException(HttpStatus.FORBIDDEN.value(), "VISITOR_BLOCKED", TrafficMessages.VISITOR_TRACKING_BLOCKED);
        }

        // 4. 更新访客最近一次访问的地区和设备信息。
        IpLocationResolver.GeoInfo geo = ipLocationResolver.getGeoInfo(ip);
        String address = IpUtils.normalize(ip);
        String agent = null;
        if (userAgent != null) {
            agent = userAgent.codePoints()
                    .filter(c -> !Character.isISOControl(c))
                    .limit(1024)
                    .collect(StringBuilder::new, StringBuilder::appendCodePoint, StringBuilder::append)
                    .toString();
        }

        visitor.setIpAddress(address);
        visitor.setUserAgent(agent);
        visitor.setCountry(geo.country());
        visitor.setProvince(geo.province());
        visitor.setCity(geo.city());
        visitor.setLastVisitTime(at);
        visitorMapper.visit(visitor);

        // 5. 同一事务保存一次浏览明细，不增加文章累计阅读，避免两个入口重复计数。
        BlogPageView row = BlogPageView.builder()
                .visitorId(visitor.getVisitorId())
                .userId(actor)
                .articleId(articleId)
                .siteCode(request.getSiteCode())
                .pagePath(path)
                .pageTitle(request.getPageTitle())
                .referer(referer)
                .ipAddress(address)
                .userAgent(agent)
                .viewTime(at)
                .build();
        pageViewMapper.insert(row);
        return TrackingResultVO.builder().recorded(true).build();
    }

    /**
     * 检查可选的登录信息，博客可使用当前登录 Cookie，加锁等待后要重新检查。
     */
    private Long current() {
        if (sessionManager.currentToken() == null) {
            return null;
        }
        long actor = userService.requireCurrent();
        sessionManager.requireActive(sessionManager.currentToken(), actor);
        return actor;
    }

    /**
     * 获取精确到毫秒的 UTC 访问时间。
     */
    private LocalDateTime now() {
        return LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC).truncatedTo(ChronoUnit.MILLIS);
    }

    /**
     * 返回访问参数错误，不带客户端传入的路径或id。
     */
    private BusinessException invalid() {
        return new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCode.VALIDATION_ERROR, TrafficMessages.ARTICLE_PATH_MISMATCH);
    }
}
