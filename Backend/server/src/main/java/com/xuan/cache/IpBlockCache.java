package com.xuan.cache;

import com.xuan.constant.CacheConstant;
import com.xuan.mapper.VisitorMapper;
import com.xuan.utils.TokenUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Collection;

/**
 * 缓存访客 IP 手动封禁状态，后台封禁、解封或删除访客提交后按 IP 摘要精准失效。
 */
@Component
@RequiredArgsConstructor
public class IpBlockCache {

    private final VisitorMapper visitorMapper;
    private final CacheManager cacheManager;
    private final Clock clock;

    /**
     * 按 IP 摘要读取封禁状态，命中后仍由调用方按到期时间戳判断限时封禁是否已自然解除。
     *
     * @param ipDigest 客户端 IP 摘要
     * @param ip 可信客户端 IP
     * @return 当前 IP 封禁状态与到期时间
     */
    @Cacheable(cacheNames = CacheConstant.IP_BLOCK, key = "#ipDigest", unless = "#result == null")
    public IpBlockState getState(String ipDigest, String ip) {
        // 1. 按当前时间汇总仍生效的封禁
        LocalDateTime now = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
        VisitorMapper.IpBlockSummary summary = visitorMapper.activeIpBlockSummary(ip, now);
        if (summary == null || summary.getActiveCount() <= 0) {
            return new IpBlockState(false, null);
        }
        // 2. 永久封禁优先于限时封禁
        if (summary.getPermanentCount() > 0 || summary.getLatestUntil() == null) {
            return new IpBlockState(true, null);
        }
        // 3. 限时封禁取最晚到期时间
        long untilMillis = summary.getLatestUntil().toInstant(ZoneOffset.UTC).toEpochMilli();
        return new IpBlockState(true, untilMillis);
    }

    /** 封禁状态变更提交后按 IP 摘要失效，无事务时立即生效。 */
    public void evictAfterCommit(Collection<String> ips) {
        if (ips == null || ips.isEmpty()) {
            return;
        }
        // 1. 过滤空地址，去重后生成缓存键
        var keys = ips.stream()
                .filter(ip -> ip != null && !ip.isBlank())
                .distinct()
                .map(TokenUtils::digest)
                .toList();
        // 2. 提交后清理对应的封禁状态
        new AccessCacheEviction(cacheManager.getCache(CacheConstant.IP_BLOCK), keys).schedule();
    }

    /**
     * 按 IP 缓存的封禁状态。
     *
     * @param blocked 是否存在封禁记录
     * @param blockedUntilEpochMilli 限时封禁截止时间戳，未封禁或永久封禁时为 null
     */
    public record IpBlockState(boolean blocked, Long blockedUntilEpochMilli) {

        /**
         * 判断封禁是否已自然到期。
         *
         * @param nowMillis 当前 UTC 毫秒时间戳
         * @return 封禁是否仍在生效
         */
        public boolean isActiveAt(long nowMillis) {
            return blocked && (blockedUntilEpochMilli == null || blockedUntilEpochMilli > nowMillis);
        }
    }
}
