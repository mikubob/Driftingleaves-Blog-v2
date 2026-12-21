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

/** 验证客户端中断下载时由专门处理器静默接管，不再进入统一 JSON 异常写回。 */
class GlobalExceptionHandlerTest {

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler(mock(RateLimitConfiguration.class));
    private final ExceptionHandlerMethodResolver resolver =
            new ExceptionHandlerMethodResolver(GlobalExceptionHandler.class);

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
