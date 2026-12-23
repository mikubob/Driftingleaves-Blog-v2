package com.xuan.exception;

import com.xuan.result.Result;
import lombok.Getter;

import java.util.List;

/**
 * 业务异常类 - 封装可安全展示给前端用户的业务失败状态、错误码与字段明细
 * 由全局异常处理器统一捕获并转换为标准 HTTP 响应，支持携带限流重试秒数与字段级冲突提示。
 */
@Getter
public class BusinessException extends RuntimeException {

    /**
     * 对应的 HTTP 响应状态码（如 400、403、404、409、429）
     */
    private final int status;

    /**
     * 统一业务错误码（对应 ErrorCodeConstant 中的常量）
     */
    private final String code;

    /**
     * 建议客户端等待重试的秒数（用于 429/临时受限场景写入 Retry-After 头，无需重试时为 null）
     */
    private final Integer retryAfter;

    /**
     * 可返回给客户端的不可变字段级错误列表
     */
    private final List<Result.FieldError> errors;

    /**
     * 创建基础业务异常
     *
     * @param status  HTTP 状态码
     * @param code    业务错误码
     * @param message 面向用户的中文提示文案
     */
    public BusinessException(int status, String code, String message) {
        this(status, code, message, null);
    }

    /**
     * 创建可携带重试等待时间的业务异常
     *
     * @param status     HTTP 状态码
     * @param code       业务错误码
     * @param message    面向用户的中文提示文案
     * @param retryAfter 建议等待重试的秒数，可为 null
     */
    public BusinessException(int status, String code, String message, Integer retryAfter) {
        this(status, code, message, retryAfter, List.of());
    }

    /**
     * 创建可携带字段级错误明细的业务异常
     * 仅保留字段名与原因说明的只读拷贝，不透出原始用户输入或数据库内部细节。
     *
     * @param status     HTTP 状态码
     * @param code       业务错误码
     * @param message    面向用户的中文提示文案
     * @param retryAfter 建议等待重试的秒数，可为 null
     * @param errors     字段级错误列表
     */
    public BusinessException(int status, String code, String message, Integer retryAfter,
            List<Result.FieldError> errors) {
        super(message);
        this.status = status;
        this.code = code;
        this.retryAfter = retryAfter;
        this.errors = List.copyOf(errors);
    }
}
