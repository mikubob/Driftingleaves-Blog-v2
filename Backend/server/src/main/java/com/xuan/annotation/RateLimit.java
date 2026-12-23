package com.xuan.annotation;

import com.xuan.constant.RateLimitConstant;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 请求限流注解 - 标记需要执行固定时间窗口频控的业务接口方法
 * 默认按客户端 IP 统计请求频率，必要时叠加用户 ID 或会话令牌维度联合计数，防止接口被高频滥用。
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface RateLimit {

    /**
     * 限流操作标识名
     * 同名操作共享同一个限流计数窗口，名称由服务端固定配置。
     *
     * @return 限流操作名
     */
    String value();

    /**
     * 单个时间窗口内每个统计维度允许的最大请求次数
     *
     * @return 窗口内允许的请求次数上限
     */
    int limit();

    /**
     * 固定限流时间窗口时长（单位：秒）
     *
     * @return 限流窗口时长（秒）
     */
    int windowSeconds() default RateLimitConstant.WINDOW_SECONDS;

    /**
     * 除客户端 IP 外需要叠加校验的身份维度
     * 配置为 USER 或 TOKEN 时，请求必须已通过登录认证。
     *
     * @return 需要检查的身份维度
     */
    Dimension dimension() default Dimension.IP;

    /**
     * 限流身份维度枚举 - 定义参与限流计数的身份来源
     * 所有用户或令牌身份均从服务端会话读取，绝不信任客户端透传的 userId。
     */
    enum Dimension {
        /**
         * 仅按客户端 IP 限流
         */
        IP,
        /**
         * 同时按客户端 IP 与服务端登录用户 ID 限流
         */
        USER,
        /**
         * 同时按客户端 IP 与当前会话令牌限流
         */
        TOKEN
    }
}
