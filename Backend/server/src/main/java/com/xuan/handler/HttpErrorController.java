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
 * Servlet 容器统一错误接口
 */
@Slf4j
@RestController
@RequiredArgsConstructor
public class HttpErrorController implements ErrorController {

    private final RateLimitConfiguration rateLimits;

    /**
     * 处理容器分发错误，保留原 HTTP 状态码并返回统一错误结构。
     *
     * @param request 当前 HTTP 请求
     * @return 统一错误响应
     */
    @RequestMapping("/error")
    public ResponseEntity<Result<Void>> error(HttpServletRequest request) {
        Object value = request.getAttribute(RequestDispatcher.ERROR_STATUS_CODE);
        int status = value instanceof Integer code ? code : HttpStatus.INTERNAL_SERVER_ERROR.value();
        if (status == HttpStatus.NOT_FOUND.value()) {
            rateLimits.recordNotFoundResponse(request);
        }
        String code = mapErrorCode(status);
        log.warn("容器错误处理: status={}, code={}", status, code);
        return ResponseEntity.status(status).body(Result.error(code, MessageConstant.PROCESSING_FAILED));
    }

    /**
     * 将 HTTP 状态码映射为公开错误码。
     *
     * @param status HTTP 状态码
     * @return 错误码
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
