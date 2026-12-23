package com.xuan.handler;

import com.xuan.config.RateLimitConfiguration;
import com.xuan.constant.ErrorCodeConstant;
import com.xuan.constant.MessageConstant;
import com.xuan.result.Result;
import jakarta.servlet.RequestDispatcher;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.webmvc.error.ErrorController;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Servlet 容器错误处理器 - 承接未进入 Spring MVC 异常链的容器级错误转发
 * 保留原始 HTTP 状态码并输出统一 JSON 错误结构，同时在容器级 404 时补齐高频 404 防护计数，避免默认白页泄露框架信息。
 */
@Slf4j
@RestController
@RequiredArgsConstructor
public class HttpErrorController implements ErrorController {

    /**
     * 限流与 404 防护配置组件
     */
    private final RateLimitConfiguration rateLimits;

    /**
     * 处理 Servlet 容器转发至 {@code /error} 的错误请求
     * 保留原始 HTTP 状态码，并在 404 场景下同步触发 404 计数防护。
     *
     * @param request 当前 HTTP 请求
     * @return 统一格式的 JSON 错误响应
     */
    @RequestMapping("/error")
    public ResponseEntity<Result<Void>> error(HttpServletRequest request) {
        // 1. 提取容器记录的原始错误状态码，缺省兜底为 500
        Object value = request.getAttribute(RequestDispatcher.ERROR_STATUS_CODE);
        int status = value instanceof Integer code ? code : HttpStatus.INTERNAL_SERVER_ERROR.value();

        // 2. 容器级 404 同样计入高频 404 防扫描限流
        if (status == HttpStatus.NOT_FOUND.value()) {
            rateLimits.recordNotFoundResponse(request);
        }

        // 3. 映射标准业务错误码并记录脱敏告警日志
        String code = mapErrorCode(status);
        log.warn("容器错误处理: status={}, code={}", status, code);
        return ResponseEntity.status(status).body(Result.error(code, MessageConstant.PROCESSING_FAILED));
    }

    /**
     * 将常见 HTTP 错误状态码映射为对外统一的业务错误码
     *
     * @param status HTTP 状态码
     * @return 对应的标准错误码
     */
    private String mapErrorCode(int status) {
        if (status == HttpStatus.BAD_REQUEST.value()) {
            return ErrorCodeConstant.VALIDATION_ERROR;
        }
        if (status == HttpStatus.NOT_FOUND.value()) {
            return ErrorCodeConstant.NOT_FOUND;
        }
        if (status == HttpStatus.METHOD_NOT_ALLOWED.value()) {
            return ErrorCodeConstant.METHOD_NOT_ALLOWED;
        }
        if (status == HttpStatus.CONTENT_TOO_LARGE.value()) {
            return ErrorCodeConstant.PAYLOAD_TOO_LARGE;
        }
        if (status == HttpStatus.UNSUPPORTED_MEDIA_TYPE.value()) {
            return ErrorCodeConstant.UNSUPPORTED_MEDIA_TYPE;
        }
        return ErrorCodeConstant.INTERNAL_ERROR;
    }
}
