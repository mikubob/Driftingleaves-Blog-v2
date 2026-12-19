package com.xuan.cache;

import com.xuan.constant.AuthConstant;
import com.xuan.constant.CacheConstant;
import com.xuan.mapper.AuthorizationMapper;
import com.xuan.vo.CapabilitiesVO;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

/**
 * 缓存用户有效角色、权限码及数据范围，授权变更提交后按用户 ID 精准失效。
 */
@Component
public class UserAuthCache {

    private final AuthorizationMapper authorizationMapper;
    private final CacheManager cacheManager;
    private final TransactionTemplate readOnlyTx;

    /**
     * 使用只读事务查询授权，按用户缓存有效权限。
     *
     * @param authorizationMapper 授权数据访问接口
     * @param cacheManager 事务提交后清理缓存
     * @param transactionManager 只读事务管理器
     */
    public UserAuthCache(AuthorizationMapper authorizationMapper,
                         CacheManager cacheManager,
                         PlatformTransactionManager transactionManager) {
        this.authorizationMapper = authorizationMapper;
        this.cacheManager = cacheManager;
        // 让角色和权限查询读取同一份数据快照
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
    @Cacheable(cacheNames = CacheConstant.USER_AUTHZ, key = "#userId", unless = "#result == null")
    public CapabilitiesVO loadCapabilities(long userId) {
        return readOnlyTx.execute(status -> {
            // 1. 按权限码合并真正授予它的角色范围，用 TreeMap 让响应按字典序排列。
            Map<String, String> scopes = new TreeMap<>();
            for (AuthorizationMapper.Grant grant : authorizationMapper.grants(userId)) {
                scopes.merge(grant.getPermissionCode(), grant.getDataScope(),
                        (left, right) -> AuthConstant.SCOPE_ALL.equals(left) || AuthConstant.SCOPE_ALL.equals(right)
                                ? AuthConstant.SCOPE_ALL : AuthConstant.SCOPE_SELF);
            }

            // 2. 返回有效角色、权限和各自范围，不能按角色名给通配权限。
            return CapabilitiesVO.builder()
                    .roleCodes(authorizationMapper.roleCodes(userId))
                    .permissionCodes(List.copyOf(scopes.keySet()))
                    .dataScopes(scopes)
                    .build();
        });
    }

    /** 授权变更提交后按用户 ID 失效，无事务时立即生效。 */
    public void evictAfterCommit(long userId) {
        evictAfterCommit(List.of(userId));
    }

    /** 逐个清理受影响的用户，单个键删除失败不影响其他用户。 */
    public void evictAfterCommit(Collection<Long> userIds) {
        if (userIds == null || userIds.isEmpty()) {
            return;
        }
        // 去重后每个用户只清理一次
        var keys = userIds.stream().filter(Objects::nonNull).distinct().toList();
        new AccessCacheEviction(cacheManager.getCache(CacheConstant.USER_AUTHZ), keys).schedule();
    }
}
