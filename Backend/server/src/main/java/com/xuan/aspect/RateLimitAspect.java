package com.xuan.aspect;

import com.xuan.annotation.RateLimit;
import com.xuan.config.RateLimitConfiguration;
import com.xuan.dto.ArticleQueryDTO;
import com.xuan.dto.DiscussionPublicQueryDTO;
import com.xuan.utils.IdUtils;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * 按注解限制请求频率，在 MVC 权限检查后执行，已有认证限流的接口不重复计数。
 */
@Aspect
@Component
@Order(50)
@RequiredArgsConstructor
public class RateLimitAspect {

    private final RateLimitConfiguration rateLimits;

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
            } else if (argument instanceof DiscussionPublicQueryDTO query) {
                IdUtils.parse(query.getParentId());
            }
        }

        rateLimits.publicRead(request);
        return point.proceed();
    }

    /** 只在 HTTP 请求中执行注解限流。 */
    @Around("@annotation(rule)")
    public Object around(ProceedingJoinPoint point, RateLimit rule) throws Throwable {
        ServletRequestAttributes attributes = (ServletRequestAttributes) RequestContextHolder.getRequestAttributes();
        if (attributes != null) {
            rateLimits.consume(attributes.getRequest(), rule);
        }
        return point.proceed();
    }
}
