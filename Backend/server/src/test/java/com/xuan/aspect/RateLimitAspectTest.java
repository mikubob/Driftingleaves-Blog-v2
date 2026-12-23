package com.xuan.aspect;

import com.xuan.annotation.RateLimit;
import com.xuan.config.RateLimitConfiguration;
import com.xuan.dto.ArticleQueryDTO;
import com.xuan.exception.BusinessException;
import com.xuan.service.impl.ArticleServiceImpl;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.aop.aspectj.AspectJExpressionPointcut;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 限流切面测试类 - 验证 RateLimitAspect 切面的切点匹配与限流拦截边界行为
 * 覆盖公开读取切点范围、配额耗尽前置阻断、查询参数前置校验与内部无请求上下文放行等场景
 */
class RateLimitAspectTest {

    /**
     * 验证公开读取限流切点仅匹配公开查询方法，不拦截后台详情等非公开方法
     */
    @Test
    void limitsPublicReadsOnly() throws NoSuchMethodException {
        // 1. 提取公开读取通知上的 AspectJ 切点表达式
        var advice = RateLimitAspect.class.getMethod("publicReads", ProceedingJoinPoint.class);
        var pointcut = new AspectJExpressionPointcut();
        pointcut.setExpression(advice.getAnnotation(Around.class).value());

        // 2. 验证公开列表方法命中切点，后台详情方法不命中
        assertTrue(pointcut.matches(ArticleServiceImpl.class.getMethod("publicArticles", ArticleQueryDTO.class),
                ArticleServiceImpl.class));
        assertFalse(pointcut.matches(ArticleServiceImpl.class.getMethod("detail", long.class),
                ArticleServiceImpl.class));
    }

    /**
     * 清理当前线程绑定的 HTTP 请求上下文
     */
    @AfterEach
    void clearRequest() {
        RequestContextHolder.resetRequestAttributes();
    }

    /**
     * 验证限流配额耗尽时直接抛出限流异常，不执行目标业务方法
     */
    @Test
    void stopsBeforeBusinessMethodWhenQuotaIsExhausted() throws Throwable {
        // 1. 构造切面依赖、模拟请求上下文并配置限流器抛出 429 异常
        var limits = mock(RateLimitConfiguration.class);
        var aspect = new RateLimitAspect(limits);
        var point = mock(ProceedingJoinPoint.class);
        var rule = mock(RateLimit.class);
        var request = new MockHttpServletRequest();
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        doThrow(new BusinessException(429, "RATE_LIMITED", "请求过于频繁", 5)).when(limits).consume(request, rule);

        // 2. 执行环绕通知并确认被测方法未被调用
        assertThrows(BusinessException.class, () -> aspect.around(point, rule));
        verify(point, never()).proceed();
    }

    /**
     * 验证无请求上下文的内部调用直接放行，有请求时先校验查询参数合法性再扣减公开读配额
     */
    @Test
    void validatesQueryBeforeChargingAndSkipsInternalCalls() throws Throwable {
        // 1. 无 HTTP 请求上下文时直接执行目标方法，不触发限流
        var limits = mock(RateLimitConfiguration.class);
        var aspect = new RateLimitAspect(limits);
        var point = mock(ProceedingJoinPoint.class);
        aspect.publicReads(point);
        verify(point).proceed();

        // 2. 绑定请求上下文并传入非法分类 ID，确认参数校验先于限流扣减失败
        var request = new MockHttpServletRequest("GET", "/blog/articles");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        var query = new ArticleQueryDTO();
        query.setCategoryId("01");
        when(point.getArgs()).thenReturn(new Object[]{query});
        assertThrows(BusinessException.class, () -> aspect.publicReads(point));
        verifyNoInteractions(limits);

        // 3. 修正为合法分类 ID 后重新调用，确认正常触发公开读限流计数
        query.setCategoryId("1");
        aspect.publicReads(point);
        verify(limits).publicRead(request);
    }
}
