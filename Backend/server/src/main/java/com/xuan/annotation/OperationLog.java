package com.xuan.annotation;

import com.xuan.enumeration.OperationLogType;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 操作日志注解 - 标记需要记录管理端审计日志的业务写方法
 * 目标对象 ID 由切面按指定参数位置提取，或在创建操作时从已知返回对象中获取；业务参数经白名单筛选后由切面统一落库。
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface OperationLog {

    /**
     * 指定本次审计记录的操作类型
     *
     * @return 操作日志类型枚举
     */
    OperationLogType type();

    /**
     * 指定被操作的资源名称
     * 由服务端代码固定声明，不接受客户端动态传入。
     *
     * @return 操作对象名称
     */
    String target();

    /**
     * 记录业务实际校验过的权限码
     * 仅用于审计落库记录，不参与任何权限授予或鉴权判断。
     *
     * @return 实际检查的权限码
     */
    String permission();

    /**
     * 指定目标对象 ID 在方法参数列表中的下标位置
     * 默认为 -1，表示不从入参提取，而在创建类操作中尝试从已知返回类型里读取主键 ID。
     *
     * @return 目标 ID 参数位置下标，默认值为 -1
     */
    int targetIdArgument() default -1;
}
