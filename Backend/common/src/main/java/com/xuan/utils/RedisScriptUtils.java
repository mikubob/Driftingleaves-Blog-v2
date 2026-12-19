package com.xuan.utils;

import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.script.DefaultRedisScript;

/** 从类路径加载各模块的 Redis Lua 脚本。 */
public final class RedisScriptUtils {

    private RedisScriptUtils() {
    }

    /**
     * 按资源路径加载脚本，并指定 Redis 返回结果的类型。
     *
     * @param <T> 脚本返回值类型
     * @param path 资源路径，从 lua/ 开始
     * @param resultType 调用方接收的脚本结果类型
     * @return 可供 Redis 模板执行的脚本
     */
    public static <T> DefaultRedisScript<T> load(String path, Class<T> resultType) {
        DefaultRedisScript<T> script = new DefaultRedisScript<>();
        script.setLocation(new ClassPathResource(path));
        script.setResultType(resultType);
        return script;
    }
}
