package com.xuan.aspect;

import com.xuan.annotation.RateLimit;
import com.xuan.constant.RateLimitConstant;
import com.xuan.dto.ArticleQueryDTO;
import com.xuan.dto.CommentPublicQueryDTO;
import com.xuan.dto.MessagePublicQueryDTO;
import com.xuan.integration.RedisRateLimiter;
import com.xuan.integration.SessionManager;
import com.xuan.properties.AuthProperties;
import com.xuan.utils.IdUtils;
import com.xuan.utils.IpUtils;
import com.xuan.utils.TokenUtils;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * 按注解限制请求频率，在 MVC 权限检查后执行，已有认证限流的接口不重复计数。
 */
@Aspect
@Component
@Order(50)
@RequiredArgsConstructor
public class RateLimitAspect {

    private static final Pattern PUBLIC_ARTICLE_FILE = Pattern.compile("/blog/articles/[^/]+/files/[^/]+/content");
    private static final Pattern PUBLIC_ARTICLE_DETAIL = Pattern.compile("/blog/articles/[^/]+");
    private static final Pattern RULE_NAME = Pattern.compile("[a-zA-Z0-9:._-]{1,100}");

    private final RedisRateLimiter redisRateLimiter;
    private final AuthProperties authProperties;
    private final SessionManager sessionManager;

    /**
     * 检查公开 GET 请求频率，在参数转换后、读取缓存或修改数据前执行。
     *
     * @param point 被拦截的方法调用
     * @return 公开查询结果
     */
    @Around("execution(public * com.xuan.service.impl.*.public*(..)) || " +
            "execution(* com.xuan.service.impl.ArticleServiceImpl.archives(..)) || " +
            "execution(* com.xuan.service.impl.ArticleServiceImpl.rankings(..)) || " +
            "execution(* com.xuan.service.impl.FeedServiceImpl.rss(..)) || " +
            "execution(* com.xuan.service.impl.FeedServiceImpl.sitemap(..)) || " +
            "execution(* com.xuan.service.impl.FileServiceImpl.attachment(..))")
    public Object publicReads(ProceedingJoinPoint point) throws Throwable {
        // 1. 仅对 HTTP GET 请求执行公开读限流，内部调用直接放行。
        ServletRequestAttributes attributes = (ServletRequestAttributes) RequestContextHolder.getRequestAttributes();
        if (attributes == null) {
            return point.proceed();
        }
        HttpServletRequest request = attributes.getRequest();
        if (!"GET".equals(request.getMethod())) {
            return point.proceed();
        }

        // 2. 计入限流次数前先校验字符串 ID 格式，拒绝前导零等非法输入。
        for (Object argument : point.getArgs()) {
            if (argument instanceof ArticleQueryDTO query) {
                IdUtils.parse(query.getCategoryId());
                IdUtils.parse(query.getTagId());
                IdUtils.parse(query.getAuthorId());
            } else if (argument instanceof CommentPublicQueryDTO query) {
                IdUtils.parse(query.getParentId());
            } else if (argument instanceof MessagePublicQueryDTO query) {
                IdUtils.parse(query.getParentId());
            }
        }

        // 3. 按访问路径计数。搜索、文章详情、订阅和站点地图还有各自的次数限制。
        String path = request.getServletPath();
        if (PUBLIC_ARTICLE_FILE.matcher(path).matches()) {
            hitIp("public-file", 120, request);
        } else if (path.startsWith("/blog/") || path.startsWith("/home/") || path.startsWith("/cv/")) {
            hitIp("public-get", 120, request);
            if ("/blog/articles".equals(path) && request.getParameter("keyword") != null) {
                hitIp("public-search", 10, request);
            }
            if (PUBLIC_ARTICLE_DETAIL.matcher(path).matches()) {
                hitIp("public-detail", 60, request);
            }
            if (path.equals("/blog/rss.xml") || path.equals("/blog/sitemap.xml")) {
                hitIp("public-xml", 30, request);
            }
        }
        return point.proceed();
    }

    /**
     * 按操作和可信客户端 IP 统计一分钟内的请求次数。
     */
    private void hitIp(String operation, int limit, HttpServletRequest request) {
        String clientIp = String.valueOf(IpUtils.clientIp(request, authProperties.getTrustedProxies()));
        String key = authProperties.getRedisPrefix() + "rate:interface:" + operation + ":ip:" + TokenUtils.digest(clientIp);
        redisRateLimiter.hit(List.of(key), RateLimitConstant.WINDOW_SECONDS, limit);
    }

    /**
     * 检查请求频率，按操作名、可信 IP 和登录会话计数，超限时不执行方法。
     *
     * @param point 被拦截的方法调用
     * @param rule 接口限流规则
     * @return 被拦截方法的返回值
     */
    @Around("@annotation(rule)")
    public Object around(ProceedingJoinPoint point, RateLimit rule) throws Throwable {
        // 1. 检查限流配置，只给实际 HTTP 请求计数。
        if (!RULE_NAME.matcher(rule.value()).matches() || rule.limit() < 1 || rule.windowSeconds() < 1) {
            throw new IllegalStateException("限流注解配置无效");
        }
        ServletRequestAttributes attributes =
                (ServletRequestAttributes) RequestContextHolder.getRequestAttributes();
        if (attributes == null) {
            return point.proceed();
        }

        // 2. 每次都按可信客户端 IP 计数，再按配置补上用户或会话维度。
        HttpServletRequest request = attributes.getRequest();
        String prefix = authProperties.getRedisPrefix() + "rate:interface:" + rule.value() + ":";
        List<String> keys = new ArrayList<>();
        keys.add(prefix + "ip:" + TokenUtils.digest(
                String.valueOf(IpUtils.clientIp(request, authProperties.getTrustedProxies()))));
        if (rule.dimension() != RateLimit.Dimension.IP) {
            long userId = sessionManager.currentUserId();
            String identity = rule.dimension() == RateLimit.Dimension.USER ? Long.toString(
                    userId) : sessionManager.currentToken();
            keys.add(prefix + rule.dimension().name() + ":" + TokenUtils.digest(identity));
        }

        // 3. 所有维度都通过后才执行具体操作。
        redisRateLimiter.hit(keys, rule.windowSeconds(), rule.limit());
        return point.proceed();
    }
}
