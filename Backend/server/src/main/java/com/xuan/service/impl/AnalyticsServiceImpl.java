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
 * 访问采集服务实现类
 * 校验上报站点和页面来源后，在同一事务内更新访客资料并写入浏览明细。
 */
@Service
@RequiredArgsConstructor
public class AnalyticsServiceImpl implements IAnalyticsService {

    /**
     * 公开站点配置属性，用于校验站点编码、来源域名及路径前缀
     */
    private final PublicSiteProperties publicSiteProperties;

    /**
     * 认证安全配置属性，提供可信代理列表以提取真实客户端 IP
     */
    private final AuthProperties authProperties;

    /**
     * 访客数据访问接口
     */
    private final VisitorMapper visitorMapper;

    /**
     * 页面浏览明细数据访问接口
     */
    private final PageViewMapper pageViewMapper;

    /**
     * 文章数据访问接口，用于核验公开文章路径与可见性
     */
    private final ArticleMapper articleMapper;

    /**
     * 用户服务接口，用于获取当前登录用户
     */
    private final IUserService userService;

    /**
     * 会话工具类，用于读取并复核当前登录会话状态
     */
    private final SessionUtils sessionUtils;

    /**
     * IP 归属地解析器，用于解析访问者所在国家、省份和城市
     */
    private final IpLocationResolver ipLocationResolver;

    /**
     * 系统时钟，用于生成统一的 UTC 访问时间
     */
    private final Clock clock;

    /**
     * 限流配置组件，用于对访问上报接口实施频率限制
     */
    private final RateLimitConfiguration rateLimits;

    /**
     * 按站点入口采集页面访问记录
     * 先确认上报站点与当前接口归属一致，再提取客户端 IP 与设备标识并转交核心采集流程
     *
     * @param expectedSiteCode 接口所属端站点编码
     * @param request          访问记录参数
     * @param origin           请求来源
     * @param httpRequest      当前 HTTP 请求
     * @return 访问采集结果
     */
    @Override
    @Transactional
    public TrackingResultVO trackSite(String expectedSiteCode, PageViewCreateDTO request, String origin,
            HttpServletRequest httpRequest) {
        // 1. 确认上报的站点编码与当前接口归属一致
        if (!expectedSiteCode.equals(request.getSiteCode())) {
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCodeConstant.VALIDATION_ERROR,
                    MessageConstant.SITE_MISMATCH);
        }

        // 2. 从 HTTP 请求中提取可信客户端 IP 与 User-Agent，转交核心采集逻辑落库
        String clientIp = IpUtils.clientIp(httpRequest, authProperties.getTrustedProxies());
        String userAgent = httpRequest.getHeader("User-Agent");
        return track(request, origin, clientIp, userAgent);
    }

    /**
     * 采集页面访问明细
     * 核对站点来源、页面路径与文章标识，解析地理信息并在同一事务内更新访客资料和浏览记录
     *
     * @param request   访问采集请求参数
     * @param origin    请求来源
     * @param ip        可信客户端 IP
     * @param userAgent 请求的 User-Agent
     * @return 访问采集结果
     */
    @Override
    @Transactional
    public TrackingResultVO track(PageViewCreateDTO request, String origin, String ip, String userAgent) {
        // 1. 规范化页面路径与来源页，核验站点配置并检查当前登录身份与访问限流
        String path = SitePathUtils.path(request.getPagePath());
        publicSiteProperties.requireSite(request.getSiteCode(), origin, path);
        String referer = SitePathUtils.referer(request.getReferer());
        Long actor = current();
        rateLimits.analytics(ip, request.getFingerprint(), actor);

        // 2. 提取博客文章路径标识，先拦截非文章路径却携带 articleId 的非法请求
        String prefix = "blog".equals(request.getSiteCode())
                ? publicSiteProperties.base("blog").getPath() + "/articles/"
                : "";
        String slug = !prefix.isEmpty() && path.startsWith(prefix) ? path.substring(prefix.length()) : null;
        if (slug == null && request.getArticleId() != null) {
            throw invalid();
        }

        // 3. 解析 IP 归属地、规范化 IP 地址，并过滤 User-Agent 中的控制字符与超长内容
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

        // 4. 组装浏览明细实体并落库更新访客档案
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

    /**
     * 核对公开文章并持久化访客信息与浏览明细
     *
     * @param request 访问采集请求参数
     * @param row     已组装基础信息的浏览明细对象
     * @param slug    博客文章路径标识，非文章页面时为 null
     * @param geo     客户端 IP 对应的地理归属信息
     * @return 访问采集结果
     */
    private TrackingResultVO recordVisit(PageViewCreateDTO request, BlogPageView row, String slug,
            IpLocationResolver.GeoInfo geo) {
        // 1. 若访问的是文章页，校验文章公开状态以及路径、文章 ID 是否一致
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

        // 2. 确保访客记录存在，若历史封禁已到期则自动解除限制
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

        // 3. 更新访客最近一次访问的 IP、设备信息与地理位置
        visitor.setIpAddress(row.getIpAddress());
        visitor.setUserAgent(row.getUserAgent());
        visitor.setCountry(geo.country());
        visitor.setProvince(geo.province());
        visitor.setCity(geo.city());
        visitor.setLastVisitTime(at);
        visitorMapper.visit(visitor);

        // 4. 在同一事务内保存浏览明细，不额外递增文章累计阅读量，避免与文章详情入口重复计数
        row.setVisitorId(visitor.getVisitorId());
        row.setViewTime(at);
        pageViewMapper.insert(row);
        return TrackingResultVO.builder().recorded(true).build();
    }

    /**
     * 获取当前可选的登录用户 ID
     * 未携带会话令牌时按匿名访客处理；若存在会话令牌则校验账号与会话处于有效状态
     *
     * @return 当前登录用户 ID，匿名访问时返回 null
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
     * 获取精确到毫秒的当前 UTC 时间
     *
     * @return 当前 UTC 时间
     */
    private LocalDateTime now() {
        return LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC).truncatedTo(ChronoUnit.MILLIS);
    }

    /**
     * 构造统一的文章路径参数校验异常，不回显客户端传入的路径或文章 ID
     *
     * @return 400 参数校验业务异常
     */
    private BusinessException invalid() {
        return new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCodeConstant.VALIDATION_ERROR, MessageConstant.ARTICLE_PATH_MISMATCH);
    }
}
