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

/** 缓存访客 IP 手动封禁状态，后台封禁、解封或删除访客提交后按 IP 摘要精准失效。 */
@Service
@RequiredArgsConstructor
public class IpBlockService {

    private final VisitorMapper visitorMapper;
    private final CacheManager cacheManager;
    private final Clock clock;

    /** 按 IP 摘要读取封禁状态，命中后仍由调用方按到期时间戳判断限时封禁是否已自然解除。 */
    @Cacheable(cacheNames = CacheConstant.IP_BLOCK, key = "#ipDigest", unless = "#result == null")
    public IpBlockState getState(String ipDigest, String ip) {
        LocalDateTime now = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
        VisitorMapper.IpBlockSummary summary = visitorMapper.activeIpBlockSummary(ip, now);
        if (summary == null || summary.getActiveCount() <= 0) {
            return new IpBlockState(false, null);
        }
        // 永久封禁优先于限时封禁
        if (summary.getPermanentCount() > 0 || summary.getLatestUntil() == null) {
            return new IpBlockState(true, null);
        }
        // 限时封禁取最晚到期时间
        long untilMillis = summary.getLatestUntil().toInstant(ZoneOffset.UTC).toEpochMilli();
        return new IpBlockState(true, untilMillis);
    }

    /** 封禁状态变更提交后按 IP 摘要失效，无事务时立即生效。 */
    public void evictAfterCommit(Collection<String> ips) {
        if (ips == null || ips.isEmpty()) {
            return;
        }
        // 过滤空地址，去重后生成缓存键
        var keys = ips.stream()
                .filter(ip -> ip != null && !ip.isBlank())
                .distinct()
                .map(TokenUtils::digest)
                .toList();
        // 提交后清理对应的封禁状态
        new RedisCache(cacheManager.getCache(CacheConstant.IP_BLOCK), keys).schedule();
    }

    /** 按 IP 缓存的封禁状态。 */
    public record IpBlockState(boolean blocked, Long blockedUntilEpochMilli) {

        /** 判断封禁是否已自然到期。 */
        public boolean isActiveAt(long nowMillis) {
            return blocked && (blockedUntilEpochMilli == null || blockedUntilEpochMilli > nowMillis);
        }
    }
}
