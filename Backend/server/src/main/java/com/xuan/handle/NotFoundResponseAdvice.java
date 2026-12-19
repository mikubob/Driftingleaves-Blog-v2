package com.xuan.handle;

import com.xuan.constant.HttpConstant;
import com.xuan.exception.BusinessException;
import com.xuan.integration.NotFoundRateLimiter;
import com.xuan.properties.AuthProperties;
import com.xuan.result.Result;
import com.xuan.utils.IpUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.http.server.ServletServerHttpResponse;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyAdvice;

/**
 * 记录接口返回的 404，在输出 JSON 前计数，服务故障不计入。
 */
@RestControllerAdvice
@RequiredArgsConstructor
public class NotFoundResponseAdvice implements ResponseBodyAdvice<Object> {

    private final NotFoundRateLimiter notFoundRateLimiter;
    private final AuthProperties authProperties;

    /**
     * 在响应写出时检查状态，不受方法是否返回 ResponseEntity 影响。
     *
     * @param returnType 控制器方法的返回类型
     * @param converterType 响应消息转换器类型
     * @return 是否处理当前响应
     */
    @Override
    public boolean supports(MethodParameter returnType, Class<? extends HttpMessageConverter<?>> converterType) {
        return true;
    }

    /**
     * 检查 404 次数，超限时改为返回封禁状态和剩余秒数。
     *
     * @param body 原响应体
     * @param returnType 控制器方法的返回类型
     * @param contentType 响应媒体类型
     * @param converterType 响应消息转换器类型
     * @param request 当前 HTTP 请求
     * @param response 当前 HTTP 响应
     * @return 最终写出的响应体
     */
    @Override
    public Object beforeBodyWrite(Object body, MethodParameter returnType, MediaType contentType,
            Class<? extends HttpMessageConverter<?>> converterType, ServerHttpRequest request,
            ServerHttpResponse response) {
        // 1. 仅处理符合条件的未找到响应
        if (!(body instanceof Result<?>) || !(request instanceof ServletServerHttpRequest servletRequest)
                || !(response instanceof ServletServerHttpResponse servletResponse)
                || servletResponse.getServletResponse().getStatus() != HttpStatus.NOT_FOUND.value()
                || "OPTIONS".equals(servletRequest.getServletRequest().getMethod())) {
            return body;
        }
        // 2. 执行限流检查并处理拒绝响应
        try {
            notFoundRateLimiter.record(IpUtils.clientIp(servletRequest.getServletRequest(), authProperties.getTrustedProxies()));
        } catch (BusinessException exception) {
            servletResponse.getServletResponse().setStatus(exception.getStatus());
            if (exception.getRetryAfter() != null) {
                response.getHeaders().set(HttpConstant.HEADER_RETRY_AFTER, exception.getRetryAfter().toString());
            }
            return Result.error(exception.getCode(), exception.getMessage());
        }
        return body;
    }
}
