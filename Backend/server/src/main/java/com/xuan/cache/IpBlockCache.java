package com.xuan.cache;

import com.xuan.constant.CacheNames;
import com.xuan.mapper.VisitorMapper;
import com.xuan.utils.TokenUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * 缓存访客 IP 手动封禁状态，读取回填带版本校验，后台封禁、解封或删除访客提交后按 IP 摘要精准失效。
 */
@Component
@RequiredArgsConstructor
public class IpBlockCache {

    public static final Duration TTL = Duration.ofSeconds(60);

    private final VisitorMapper visitorMapper;
    private final VersionedAccessCache versionedAccessCache;
    private final Clock clock;

    /**
     * 按 IP 摘要读取封禁状态，命中后仍由调用方按到期时间戳判断限时封禁是否已自然解除。
     *
     * @param ipDigest 客户端 IP 摘要
     * @param ip 可信客户端 IP
     * @return 当前 IP 封禁状态与到期时间
     */
    public IpBlockState getState(String ipDigest, String ip) {
        return versionedAccessCache.getOrLoad(CacheNames.IP_BLOCK, ipDigest, TTL, IpBlockState.class, () -> loadState(ip));
    }

    /**
     * 在当前事务提交后按 IP 摘要推进版本并精准失效封禁缓存；事务状态未知时也执行失效，无事务时立即失效。
     *
     * @param ips 封禁状态可能变化的 IP 集合
     */
    public void evictAfterCommit(Collection<String> ips) {
        Set<String> digests = new LinkedHashSet<>();
        if (ips != null) {
            for (String ip : ips) {
                if (ip != null && !ip.isBlank()) {
                    digests.add(TokenUtils.digest(ip));
                }
            }
        }
        if (digests.isEmpty()) {
            return;
        }
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    versionedAccessCache.invalidate(CacheNames.IP_BLOCK, digests, TTL);
                }

                @Override
                public void afterCompletion(int status) {
                    if (status == STATUS_UNKNOWN) {
                        versionedAccessCache.invalidate(CacheNames.IP_BLOCK, digests, TTL);
                    }
                }
            });
            return;
        }
        versionedAccessCache.invalidate(CacheNames.IP_BLOCK, digests, TTL);
    }

    /**
     * 直查数据库汇总指定 IP 当前有效的手动封禁状态。
     */
    private IpBlockState loadState(String ip) {
        LocalDateTime now = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
        VisitorMapper.IpBlockSummary summary = visitorMapper.activeIpBlockSummary(ip, now);
        if (summary == null || summary.getActiveCount() <= 0) {
            return new IpBlockState(false, null);
        }
        if (summary.getPermanentCount() > 0 || summary.getLatestUntil() == null) {
            return new IpBlockState(true, null);
        }
        long untilMillis = summary.getLatestUntil().toInstant(ZoneOffset.UTC).toEpochMilli();
        return new IpBlockState(true, untilMillis);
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
