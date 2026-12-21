package com.xuan.service.impl;

import com.xuan.config.RateLimitConfiguration;
import com.xuan.constant.ErrorCodeConstant;
import com.xuan.constant.MessageConstant;
import com.xuan.constant.StatusConstant;
import com.xuan.dto.ArticleRow;
import com.xuan.dto.PageViewCreateDTO;
import com.xuan.entity.BlogPageView;
import com.xuan.entity.BlogVisitor;
import com.xuan.exception.BusinessException;
import com.xuan.mapper.ArticleMapper;
import com.xuan.mapper.PageViewMapper;
import com.xuan.mapper.VisitorMapper;
import com.xuan.properties.AuthProperties;
import com.xuan.properties.PublicSiteProperties;
import com.xuan.service.IAnalyticsService;
import com.xuan.service.IUserService;
import com.xuan.utils.IpLocationResolver;
import com.xuan.utils.IpUtils;
import com.xuan.utils.SessionUtils;
import com.xuan.utils.SitePathUtils;
import com.xuan.vo.TrackingResultVO;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;

/**
 * 访问采集服务实现类，校验站点来源和文章可见性。
 * 在同一事务内更新访客资料并写入浏览明细。
 */
@Service
@RequiredArgsConstructor
public class AnalyticsServiceImpl implements IAnalyticsService {

    private final PublicSiteProperties publicSiteProperties;
    private final AuthProperties authProperties;
    private final VisitorMapper visitorMapper;
    private final PageViewMapper pageViewMapper;
    private final ArticleMapper articleMapper;
    private final IUserService userService;
    private final SessionUtils sessionUtils;
    private final IpLocationResolver ipLocationResolver;
    private final Clock clock;
    private final RateLimitConfiguration rateLimits;

    /**
     * 校验站点归属并解析客户端信息，再保存访问记录。
     *
     * @param expectedSiteCode 接口所属端站点编码
     * @param request 访问记录参数
     * @param origin 请求来源
     * @param httpRequest 当前 HTTP 请求
     * @return 采集结果
     */
    @Override
    @Transactional
    public TrackingResultVO trackSite(String expectedSiteCode, PageViewCreateDTO request, String origin,
            HttpServletRequest httpRequest) {
        // 1. 确认上报的站点与当前接口一致。
        if (!expectedSiteCode.equals(request.getSiteCode())) {
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCodeConstant.VALIDATION_ERROR,
                    MessageConstant.SITE_MISMATCH);
        }

        // 2. 从请求中提取客户端信息。
        String clientIp = IpUtils.clientIp(httpRequest, authProperties.getTrustedProxies());
        String userAgent = httpRequest.getHeader("User-Agent");
        return track(request, origin, clientIp, userAgent);
    }

    /**
     * 核对站点来源和文章路径，在同一事务内更新访客资料并写入浏览明细。
     *
     * @param request 访问采集请求参数
     * @param origin 请求来源
     * @param ip 可信客户端 IP
     * @param userAgent 请求的 User-Agent
     * @return 访问记录结果
     */
    @Override
    @Transactional
    public TrackingResultVO track(PageViewCreateDTO request, String origin, String ip, String userAgent) {
        // 1. 核验站点来源和路径并检查限流。
        String path = SitePathUtils.path(request.getPagePath());
        publicSiteProperties.requireSite(request.getSiteCode(), origin, path);
        String referer = SitePathUtils.referer(request.getReferer());
        Long actor = current();
        rateLimits.analytics(ip, request.getFingerprint(), actor);

        // 2. 先排除路径与文章参数不匹配的请求，再解析地区和清理设备信息。
        String prefix = "blog".equals(request.getSiteCode())
                ? publicSiteProperties.base("blog").getPath() + "/articles/"
                : "";
        String slug = !prefix.isEmpty() && path.startsWith(prefix) ? path.substring(prefix.length()) : null;
        if (slug == null && request.getArticleId() != null) {
            throw invalid();
        }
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

        BlogPageView row = BlogPageView.builder()
                .userId(actor)
                .siteCode(request.getSiteCode())
                .pagePath(path)
                .pageTitle(request.getPageTitle())
                .referer(referer)
                .ipAddress(address)
                .userAgent(agent)
                .build();

        return recordVisit(request, row, slug, geo);
    }

    /** 核对公开文章后记录访客和浏览明细。 */
    private TrackingResultVO recordVisit(PageViewCreateDTO request, BlogPageView row, String slug,
            IpLocationResolver.GeoInfo geo) {
        if (slug != null) {
            ArticleRow article = articleMapper.publicArticleForTracking(slug, now());
            if (article == null) {
                throw new BusinessException(HttpStatus.NOT_FOUND.value(), ErrorCodeConstant.NOT_FOUND,
                        MessageConstant.ARTICLE_NOT_FOUND);
            }
            if (!row.getPagePath().equals(publicSiteProperties.base("blog").getPath() + "/articles/" + article.getSlug())
                    || request.getArticleId() != null && !request.getArticleId().equals(article.getArticleId())) {
                throw invalid();
            }
            row.setArticleId(article.getArticleId());
        }

        LocalDateTime at = now();
        visitorMapper.ensure(request.getFingerprint(), at);
        BlogVisitor visitor = visitorMapper.loadFingerprint(request.getFingerprint());
        if (Integer.valueOf(StatusConstant.VISITOR_BLOCKED).equals(visitor.getIsBlocked())
                && visitor.getBlockedUntil() != null
                && !visitor.getBlockedUntil().isAfter(at)) {
            visitor.setIsBlocked(StatusConstant.VISITOR_NORMAL);
            visitor.setBlockedUntil(null);
            visitor.setBlockedIpAddress(null);
            visitorMapper.restriction(visitor);
        }

        // 更新访客最近一次访问的地区和设备信息。
        visitor.setIpAddress(row.getIpAddress());
        visitor.setUserAgent(row.getUserAgent());
        visitor.setCountry(geo.country());
        visitor.setProvince(geo.province());
        visitor.setCity(geo.city());
        visitor.setLastVisitTime(at);
        visitorMapper.visit(visitor);

        // 同一事务保存一次浏览明细，不增加文章累计阅读，避免两个入口重复计数。
        row.setVisitorId(visitor.getVisitorId());
        row.setViewTime(at);
        pageViewMapper.insert(row);
        return TrackingResultVO.builder().recorded(true).build();
    }

    /**
     * 检查可选的登录信息，博客可使用当前登录 Cookie。
     */
    private Long current() {
        if (sessionUtils.currentToken() == null) {
            return null;
        }
        long actor = userService.requireCurrent();
        sessionUtils.requireActive(sessionUtils.currentToken(), actor);
        return actor;
    }

    /**
     * 获取精确到毫秒的 UTC 访问时间。
     */
    private LocalDateTime now() {
        return LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC).truncatedTo(ChronoUnit.MILLIS);
    }

    /**
     * 返回访问参数错误，不带客户端传入的路径或 ID。
     */
    private BusinessException invalid() {
        return new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCodeConstant.VALIDATION_ERROR, MessageConstant.ARTICLE_PATH_MISMATCH);
    }
}
