package com.xuan.handler;

import com.xuan.config.RateLimitConfiguration;
import org.apache.catalina.connector.ClientAbortException;
import org.junit.jupiter.api.Test;
import org.springframework.web.context.request.async.AsyncRequestNotUsableException;
import org.springframework.web.method.annotation.ExceptionHandlerMethodResolver;

import java.io.IOException;
import java.lang.reflect.Method;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.Mockito.mock;

/**
 * 全局异常处理器测试类 - 验证 GlobalExceptionHandler 对客户端断开连接异常的路由与静默处理行为
 * 覆盖 AsyncRequestNotUsableException 与 ClientAbortException 命中无返回值静默处理方法、避免二次写入 JSON 响应等场景
 */
class GlobalExceptionHandlerTest {

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler(mock(RateLimitConfiguration.class));
    private final ExceptionHandlerMethodResolver resolver =
            new ExceptionHandlerMethodResolver(GlobalExceptionHandler.class);

    /**
     * 验证异步请求不可用异常路由至返回 void 的 clientAborted 方法且静默处理不抛错
     */
    @Test
    void routesAsyncRequestNotUsableToSilentVoidHandler() {
        AsyncRequestNotUsableException exception =
                new AsyncRequestNotUsableException("broken pipe", new IOException("Connection reset by peer"));

        Method method = resolver.resolveMethod(exception);

        assertNotNull(method);
        assertEquals("clientAborted", method.getName());
        assertEquals(void.class, method.getReturnType());
        assertDoesNotThrow(() -> handler.clientAborted(exception));
    }

    /**
     * 验证 Tomcat 客户端中断异常路由至返回 void 的 clientAborted 方法且静默处理不抛错
     */
    @Test
    void routesClientAbortExceptionToSilentVoidHandler() {
        ClientAbortException exception = new ClientAbortException("client closed", new IOException("Broken pipe"));

        Method method = resolver.resolveMethod(exception);

        assertNotNull(method);
        assertEquals("clientAborted", method.getName());
        assertEquals(void.class, method.getReturnType());
        assertDoesNotThrow(() -> handler.clientAborted(exception));
    }
}
