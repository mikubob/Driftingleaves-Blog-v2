package com.xuan.result;

import com.xuan.constant.ErrorCodeConstant;
import com.xuan.constant.MessageConstant;

import java.util.List;

/**
 * 统一接口响应，成功和失败都返回 data、errors 字段。
 *
 * @param <T> 业务数据类型
 * @param code 业务响应码
 * @param msg 响应提示
 * @param data 业务数据
 * @param errors 字段错误列表
 */
public record Result<T>(String code, String msg, T data, List<FieldError> errors) {

    /**
     * 生成成功响应，没有业务结果就传 null。
     *
     * @param <T> 业务数据类型
     * @param data 业务数据
     * @return 成功响应
     */
    public static <T> Result<T> ok(T data) {
        return new Result<>(ErrorCodeConstant.OK, MessageConstant.SUCCESS, data, List.of());
    }

    /**
     * 生成失败响应，不带内部异常详情。
     *
     * @param code 业务错误码
     * @param message 面向用户的提示
     * @return 失败响应
     */
    public static Result<Void> error(String code, String message) {
        return new Result<>(code, message, null, List.of());
    }

    /**
     * 字段错误说明，只返回字段名和原因，不返回用户输入。
     *
     * @param field 字段名
     * @param message 错误原因
     */
    public record FieldError(String field, String message) {

    }
}
