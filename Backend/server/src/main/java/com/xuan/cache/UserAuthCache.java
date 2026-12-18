package com.xuan.cache;

import com.xuan.constant.AuthConstant;
import com.xuan.constant.CacheNames;
import com.xuan.mapper.AuthorizationMapper;
import com.xuan.vo.CapabilitiesVO;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * 缓存用户有效角色、权限码及数据范围，读取回填带版本校验，授权变更提交后按用户 ID 精准失效。
 */
@Component
public class UserAuthCache {

    public static final Duration TTL = Duration.ofMinutes(5);

    private final AuthorizationMapper authorizationMapper;
    private final VersionedAccessCache versionedAccessCache;
    private final TransactionTemplate readOnlyTx;

    /**
     * 使用只读事务查询授权，按用户缓存有效权限。
     *
     * @param authorizationMapper 授权数据访问接口
     * @param versionedAccessCache 带版本校验的访问控制缓存
     * @param transactionManager 只读事务管理器
     */
    public UserAuthCache(AuthorizationMapper authorizationMapper,
                         VersionedAccessCache versionedAccessCache,
                         PlatformTransactionManager transactionManager) {
        this.authorizationMapper = authorizationMapper;
        this.versionedAccessCache = versionedAccessCache;
        this.readOnlyTx = new TransactionTemplate(transactionManager);
        this.readOnlyTx.setReadOnly(true);
        this.readOnlyTx.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
    }

    /**
     * 读取用户当前有效角色、权限码和各自数据范围；命中缓存时不开启数据库事务，未命中时在同一只读事务中回源读取。
     *
     * @param userId 用户 ID
     * @return 当前有效角色、权限及各自的数据范围
     */
    public CapabilitiesVO loadCapabilities(long userId) {
        return versionedAccessCache.getOrLoad(CacheNames.USER_AUTHZ, Long.toString(userId), TTL,
                CapabilitiesVO.class, () -> queryCapabilities(userId));
    }

    /**
     * 在当前事务提交后失效指定用户的授权缓存；无事务时立即失效。
     *
     * @param userId 用户 ID
     */
    public void evictAfterCommit(long userId) {
        evictAfterCommit(List.of(userId));
    }

    /**
     * 在当前事务提交后批量推进版本并失效受影响用户的授权缓存；事务状态未知时也执行失效，无事务时立即失效。
     *
     * @param userIds 需要刷新权限的用户 ID 集合
     */
    public void evictAfterCommit(Collection<Long> userIds) {
        Set<String> targets = new LinkedHashSet<>();
        if (userIds != null) {
            for (Long userId : userIds) {
                if (userId != null) {
                    targets.add(Long.toString(userId));
                }
            }
        }
        if (targets.isEmpty()) {
            return;
        }
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    versionedAccessCache.invalidate(CacheNames.USER_AUTHZ, targets, TTL);
                }

                @Override
                public void afterCompletion(int status) {
                    if (status == STATUS_UNKNOWN) {
                        versionedAccessCache.invalidate(CacheNames.USER_AUTHZ, targets, TTL);
                    }
                }
            });
            return;
        }
        versionedAccessCache.invalidate(CacheNames.USER_AUTHZ, targets, TTL);
    }

    /**
     * 在只读事务内直查数据库汇总用户的有效角色、权限码与数据范围。
     */
    private CapabilitiesVO queryCapabilities(long userId) {
        return readOnlyTx.execute(status -> {
            // 1. 按权限码合并真正授予它的角色范围，用 TreeMap 让响应按字典序排列。
            Map<String, String> scopes = new TreeMap<>();
            for (AuthorizationMapper.Grant grant : authorizationMapper.grants(userId)) {
                scopes.merge(grant.getPermissionCode(), grant.getDataScope(),
                        (left, right) -> AuthConstant.SCOPE_ALL.equals(left) || AuthConstant.SCOPE_ALL.equals(right) ? AuthConstant.SCOPE_ALL : AuthConstant.SCOPE_SELF);
            }

            // 2. 返回有效角色、权限和各自范围，不能按角色名给通配权限。
            return CapabilitiesVO.builder()
                    .roleCodes(authorizationMapper.roleCodes(userId))
                    .permissionCodes(List.copyOf(scopes.keySet()))
                    .dataScopes(scopes)
                    .build();
        });
    }
}
