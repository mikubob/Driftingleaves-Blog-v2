package com.xuan.result;

import com.xuan.constant.ErrorCodeConstant;
import com.xuan.constant.MessageConstant;

import java.util.List;

/**
 * 统一接口响应类 - 封装所有 HTTP 接口返回的状态码、提示消息、业务数据与字段错误列表
 * 成功和失败响应均保持一致的顶层结构，固定包含 code、msg、data 与 errors 四个字段。
 *
 * @param <T>    业务载荷数据类型
 * @param code   业务响应码（成功固定为 OK）
 * @param msg    面向客户端的中文响应提示
 * @param data   业务返回数据，无返回值或失败时为 null
 * @param errors 字段级校验错误明细列表，无错误时为空列表
 */
public record Result<T>(String code, String msg, T data, List<FieldError> errors) {

    /**
     * 构造成功响应对象
     * 无返回数据场景直接传入 null。
     *
     * @param <T>  业务数据类型
     * @param data 业务返回数据
     * @return 业务码为 OK 的成功响应
     */
    public static <T> Result<T> ok(T data) {
        return new Result<>(ErrorCodeConstant.OK, MessageConstant.SUCCESS, data, List.of());
    }

    /**
     * 构造通用失败响应对象
     * 仅返回业务错误码与用户友好提示，不携带内部异常堆栈详情。
     *
     * @param code    业务错误码
     * @param message 面向用户的中文错误提示
     * @return 数据为空的失败响应
     */
    public static Result<Void> error(String code, String message) {
        return new Result<>(code, message, null, List.of());
    }

    /**
     * 字段级错误明细记录 - 描述单个请求参数的校验或冲突原因
     * 仅暴露字段标识与原因文案，不回显用户原始输入值。
     *
     * @param field   触发校验失败的字段名
     * @param message 面向用户的中文错误原因
     */
    public record FieldError(String field, String message) {

    }
}
