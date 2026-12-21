package com.xuan.utils;

import lombok.extern.slf4j.Slf4j;
import org.springframework.cache.Cache;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.List;

/** 授权和封禁在写事务内收集受影响的键，提交后再删除，避免其他请求提前回填旧状态。 */
@Slf4j
public record RedisCache(Cache cache, List<?> keys) implements TransactionSynchronization {

    /** 无事务时直接清理。 */
    public void schedule() {
        if (cache == null || keys.isEmpty()) {
            return;
        }
        // 1. 事务内延迟到提交后清理
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(this);
            return;
        }
        // 2. 无事务时立即清理
        afterCommit();
    }

    /** 逐键清理缓存，单个键失败时继续处理。 */
    @Override
    public void afterCommit() {
        for (Object key : keys) {
            try {
                cache.evict(key);
            } catch (RuntimeException exception) {
                log.warn("缓存删除失败，等待自动过期，缓存域={}，异常类型={}", cache.getName(), exception.getClass().getSimpleName());
            }
        }
    }
}
