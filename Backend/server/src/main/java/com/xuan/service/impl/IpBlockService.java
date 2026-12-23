package com.xuan.service.impl;

import com.xuan.constant.CacheConstant;
import com.xuan.mapper.VisitorMapper;
import com.xuan.utils.RedisCache;
import com.xuan.utils.TokenUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Collection;

/**
 * IP 封禁状态服务实现类
 * 按 IP 摘要缓存永久和限时封禁结果，封禁状态变更提交后清理对应缓存。
 */
@Service
@RequiredArgsConstructor
public class IpBlockService {

    /**
     * 访客数据访问层，用于查询指定 IP 当前生效的封禁汇总信息
     */
    private final VisitorMapper visitorMapper;

    /**
     * Spring 缓存管理器，用于获取 IP 封禁缓存并按需触发提交后失效
     */
    private final CacheManager cacheManager;

    /**
     * 系统时钟，用于获取当前 UTC 时间以判定限时封禁是否生效
     */
    private final Clock clock;

    /**
     * 按 IP 摘要查询当前封禁状态并写入缓存
     * 缓存命中后仍由调用方结合到期时间戳判断限时封禁是否已自然解除
     *
     * @param ipDigest IP 摘要，用作缓存键
     * @param ip 访客原始 IP 地址
     * @return IP 封禁状态快照
     */
    @Cacheable(cacheNames = CacheConstant.IP_BLOCK, key = "#ipDigest", unless = "#result == null")
    public IpBlockState getState(String ipDigest, String ip) {
        // 1. 获取当前 UTC 时间，查询该 IP 当前生效的封禁汇总记录
        LocalDateTime now = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
        VisitorMapper.IpBlockSummary summary = visitorMapper.activeIpBlockSummary(ip, now);
        if (summary == null || summary.getActiveCount() <= 0) {
            return new IpBlockState(false, null);
        }

        // 2. 永久封禁优先级高于限时封禁，存在永久封禁时直接返回永久生效状态
        if (summary.getPermanentCount() > 0 || summary.getLatestUntil() == null) {
            return new IpBlockState(true, null);
        }

        // 3. 仅存在限时封禁时，取最晚到期时间转换为毫秒时间戳返回
        long untilMillis = summary.getLatestUntil().toInstant(ZoneOffset.UTC).toEpochMilli();
        return new IpBlockState(true, untilMillis);
    }

    /**
     * 在封禁状态变更事务提交后按 IP 摘要精准失效缓存
     * 当前线程不存在活跃事务时会立即执行缓存清理
     *
     * @param ips 需要失效封禁缓存的 IP 地址集合
     */
    public void evictAfterCommit(Collection<String> ips) {
        // 1. 空集合直接返回，避免无意义的缓存操作
        if (ips == null || ips.isEmpty()) {
            return;
        }

        // 2. 过滤空白地址、去重后计算对应的 IP 摘要缓存键
        var keys = ips.stream()
                .filter(ip -> ip != null && !ip.isBlank())
                .distinct()
                .map(TokenUtils::digest)
                .toList();

        // 3. 登记事务提交后的缓存失效任务，无活跃事务时立即失效
        new RedisCache(cacheManager.getCache(CacheConstant.IP_BLOCK), keys).schedule();
    }

    /**
     * 按 IP 缓存的封禁状态记录
     *
     * @param blocked 是否处于封禁状态
     * @param blockedUntilEpochMilli 限时封禁截止时间戳（毫秒），永久封禁或未封禁时为 null
     */
    public record IpBlockState(boolean blocked, Long blockedUntilEpochMilli) {

        /**
         * 判断当前封禁状态在指定时刻是否依然有效
         *
         * @param nowMillis 当前时间戳（毫秒）
         * @return 仍处于封禁有效期内返回 true，否则返回 false
         */
        public boolean isActiveAt(long nowMillis) {
            return blocked && (blockedUntilEpochMilli == null || blockedUntilEpochMilli > nowMillis);
        }
    }
}
