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
 * 请求限流切面 - 拦截公开读查询与带限流注解的方法并执行频控校验
 * 切面优先级为 50，在 MVC 权限校验之后、缓存读取与业务写操作之前执行；已有专属认证限流的接口不重复计数。
 */
@Aspect
@Component
@Order(50)
@RequiredArgsConstructor
public class RateLimitAspect {

    /**
     * 限流策略执行组件
     */
    private final RateLimitConfiguration rateLimits;

    /**
     * 拦截公开读服务方法并执行公开 GET 限流校验
     * 在参数绑定后、命中缓存或访问数据库前执行，并在计数前先校验字符串 ID 参数合法性。
     *
     * @param point 被拦截的公开读方法连接点
     * @return 公开读查询结果
     * @throws Throwable 限流拦截、参数校验失败或业务方法抛出的异常
     */
    @Around("execution(public * com.xuan.service.impl.*.public*(..)) || " +
            "execution(* com.xuan.service.impl.ArticleServiceImpl.archives(..)) || " +
            "execution(* com.xuan.service.impl.ArticleServiceImpl.rankings(..)) || " +
            "execution(* com.xuan.service.impl.FeedServiceImpl.rss(..)) || " +
            "execution(* com.xuan.service.impl.FeedServiceImpl.sitemap(..)) || " +
            "execution(* com.xuan.service.impl.FileServiceImpl.attachment(..))")
    public Object publicReads(ProceedingJoinPoint point) throws Throwable {
        // 1. 仅对外部 HTTP GET 请求执行公开读限流，定时任务或服务间内部调用直接放行
        ServletRequestAttributes attributes = (ServletRequestAttributes) RequestContextHolder.getRequestAttributes();
        if (attributes == null) {
            return point.proceed();
        }
        HttpServletRequest request = attributes.getRequest();
        if (!"GET".equals(request.getMethod())) {
            return point.proceed();
        }

        // 2. 计入限流次数前先校验字符串 ID 格式，拒绝前导零等非法参数占用正常限流额度
        for (Object argument : point.getArgs()) {
            if (argument instanceof ArticleQueryDTO query) {
                IdUtils.parse(query.getCategoryId());
                IdUtils.parse(query.getTagId());
                IdUtils.parse(query.getAuthorId());
            } else if (argument instanceof DiscussionPublicQueryDTO query) {
                IdUtils.parse(query.getParentId());
            }
        }

        // 3. 扣减公开读限流额度并放行目标查询
        rateLimits.publicRead(request);
        return point.proceed();
    }

    /**
     * 拦截标记了 {@link RateLimit} 注解的业务方法并按规则执行频控
     * 仅在存在 HTTP 请求上下文时触发计数，非 Web 内部调用直接放行。
     *
     * @param point 被拦截的方法连接点
     * @param rule 方法上的限流规则注解
     * @return 被拦截方法的返回值
     * @throws Throwable 触发限流或业务方法抛出的异常
     */
    @Around("@annotation(rule)")
    public Object around(ProceedingJoinPoint point, RateLimit rule) throws Throwable {
        // 1. 存在 HTTP 请求上下文时按注解规则扣减对应维度的限流配额
        ServletRequestAttributes attributes = (ServletRequestAttributes) RequestContextHolder.getRequestAttributes();
        if (attributes != null) {
            rateLimits.consume(attributes.getRequest(), rule);
        }
        // 2. 放行目标业务方法
        return point.proceed();
    }
}
