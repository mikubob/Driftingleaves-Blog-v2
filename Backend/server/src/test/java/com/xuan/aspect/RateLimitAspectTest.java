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

/** 检查公开文章查询限流范围。 */
class RateLimitAspectTest {

    @Test
    void limitsPublicReadsOnly() throws NoSuchMethodException {
        var advice = RateLimitAspect.class.getMethod("publicReads", ProceedingJoinPoint.class);
        var pointcut = new AspectJExpressionPointcut();
        pointcut.setExpression(advice.getAnnotation(Around.class).value());
        assertTrue(pointcut.matches(ArticleServiceImpl.class.getMethod("publicArticles", ArticleQueryDTO.class),
                ArticleServiceImpl.class));
        assertFalse(pointcut.matches(ArticleServiceImpl.class.getMethod("detail", long.class),
                ArticleServiceImpl.class));
    }

    @AfterEach
    void clearRequest() {
        RequestContextHolder.resetRequestAttributes();
    }

    @Test
    void stopsBeforeBusinessMethodWhenQuotaIsExhausted() throws Throwable {
        var limits = mock(RateLimitConfiguration.class);
        var aspect = new RateLimitAspect(limits);
        var point = mock(ProceedingJoinPoint.class);
        var rule = mock(RateLimit.class);
        var request = new MockHttpServletRequest();
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        doThrow(new BusinessException(429, "RATE_LIMITED", "请求过于频繁", 5)).when(limits).consume(request, rule);

        assertThrows(BusinessException.class, () -> aspect.around(point, rule));
        verify(point, never()).proceed();
    }

    @Test
    void validatesQueryBeforeChargingAndSkipsInternalCalls() throws Throwable {
        var limits = mock(RateLimitConfiguration.class);
        var aspect = new RateLimitAspect(limits);
        var point = mock(ProceedingJoinPoint.class);
        aspect.publicReads(point);
        verify(point).proceed();
        var request = new MockHttpServletRequest("GET", "/blog/articles");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        var query = new ArticleQueryDTO();
        query.setCategoryId("01");
        when(point.getArgs()).thenReturn(new Object[]{query});
        assertThrows(BusinessException.class, () -> aspect.publicReads(point));
        verifyNoInteractions(limits);
        query.setCategoryId("1");
        aspect.publicReads(point);
        verify(limits).publicRead(request);
    }
}
