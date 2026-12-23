package com.xuan.utils;

import lombok.extern.slf4j.Slf4j;
import org.springframework.cache.Cache;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.List;

/**
 * 事务提交后缓存失效器 - 在写事务内登记受影响的缓存键并延迟至事务提交后批量删除
 * 主要用于用户授权与 IP 封禁状态变更场景，避免事务尚未提交时提前删缓存导致并发读请求将旧数据重新回填进 Redis。
 *
 * @param cache 目标 Spring Cache 缓存域实例
 * @param keys 待失效的缓存键列表
 */
@Slf4j
public record RedisCache(Cache cache, List<?> keys) implements TransactionSynchronization {

    /**
     * 调度缓存清理任务
     * 当前存在活动事务同步上下文时注册为提交后回调；无事务上下文时立即执行清理。
     */
    public void schedule() {
        if (cache == null || keys.isEmpty()) {
            return;
        }
        // 1. 处于事务同步上下文内时，延迟到事务成功提交后再执行缓存失效
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(this);
            return;
        }
        // 2. 非事务环境下立即清理
        afterCommit();
    }

    /**
     * 事务提交成功后逐键执行缓存删除
     * 单键删除异常时仅记录脱敏告警日志并继续处理其余键，避免单次 Redis 抖动中断后续清理或影响已提交业务。
     */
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
