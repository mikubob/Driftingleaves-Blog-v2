package com.xuan.utils;

import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.script.DefaultRedisScript;

/**
 * Redis Lua 脚本加载工具类 - 统一从类路径装配各业务模块的原子 Lua 脚本对象
 * 供限流、会话保 TTL 更新、文章阅读量统计及在线票据等模块复用，统一声明脚本位置与返回值类型。
 */
public final class RedisScriptUtils {

    /**
     * 工具类禁止外部实例化
     */
    private RedisScriptUtils() {
    }

    /**
     * 按类路径加载 Lua 脚本并绑定返回值反序列化类型
     *
     * @param <T> 脚本返回值类型
     * @param path 类路径下的脚本相对路径（通常以 {@code lua/} 开头）
     * @param resultType 调用方期望接收的脚本返回值类型
     * @return 已配置路径与返回类型的 {@link DefaultRedisScript} 实例
     */
    public static <T> DefaultRedisScript<T> load(String path, Class<T> resultType) {
        DefaultRedisScript<T> script = new DefaultRedisScript<>();
        script.setLocation(new ClassPathResource(path));
        script.setResultType(resultType);
        return script;
    }
}
