package com.xuan.exception;

import com.xuan.result.Result;
import lombok.Getter;

import java.util.List;

/**
 * 业务异常，文案可以展示给用户，HTTP 响应由应用层转换。
 */
@Getter
public class BusinessException extends RuntimeException {

    /** HTTP 响应状态码。 */
    private final int status;
    /** 业务错误码。 */
    private final String code;
    /** 建议等待的秒数，无需重试时为空。 */
    private final Integer retryAfter;
    /** 可返回给客户端的字段错误。 */
    private final List<Result.FieldError> errors;

    /**
     * 创建业务异常。
     *
     * @param status HTTP 状态码
     * @param code 业务错误码
     * @param message 面向用户的提示
     */
    public BusinessException(int status, String code, String message) {
        this(status, code, message, null);
    }

    /**
     * 创建可携带重试等待时间的业务异常。
     *
     * @param status HTTP 状态码
     * @param code 业务错误码
     * @param message 面向用户的提示
     * @param retryAfter 建议等待秒数，可为空
     */
    public BusinessException(int status, String code, String message, Integer retryAfter) {
        this(status, code, message, retryAfter, List.of());
    }

    /**
     * 创建字段冲突异常，只保存字段名和说明，不带用户输入或数据库信息。
     *
     * @param status HTTP 状态码
     * @param code 业务错误码
     * @param message 面向用户的提示
     * @param retryAfter 建议等待秒数，可为空
     * @param errors 字段错误列表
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
