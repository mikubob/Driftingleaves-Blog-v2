package com.xuan.annotation;

import com.xuan.enumeration.OperationLogType;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 操作日志注解，目标id取指定参数或创建结果，业务参数由切面保存。
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface OperationLog {

    /**
     * 指定要记录的操作类型。
     */
    OperationLogType type();

    /**
     * 资源名称由服务端写死。
     */
    String target();

    /**
     * 记录业务实际检查过的权限码，不用它来授予权限。
     */
    String permission();

    /**
     * 这里指定目标 ID 是第几个参数；创建操作从已知返回类型里取 ID。
     */
    int targetIdArgument() default -1;
}
