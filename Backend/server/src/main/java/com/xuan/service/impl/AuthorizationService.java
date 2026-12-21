package com.xuan.service.impl;

import com.xuan.constant.AuthConstant;
import com.xuan.constant.CacheConstant;
import com.xuan.mapper.AuthorizationMapper;
import com.xuan.utils.RedisCache;
import com.xuan.vo.CapabilitiesVO;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

/** 缓存用户有效角色、权限码及数据范围，授权变更提交后按用户 ID 精准失效。 */
@Service
@RequiredArgsConstructor
public class AuthorizationService {

    private final AuthorizationMapper authorizationMapper;
    private final CacheManager cacheManager;

    /** 只有缓存未命中时，才在同一快照中读取角色与授权。 */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    @Cacheable(cacheNames = CacheConstant.USER_AUTHZ, key = "#userId", unless = "#result == null")
    public CapabilitiesVO loadCapabilities(long userId) {
        Map<String, String> scopes = new TreeMap<>();
        for (AuthorizationMapper.Grant grant : authorizationMapper.grants(userId)) {
            scopes.merge(grant.getPermissionCode(), grant.getDataScope(),
                    (left, right) -> AuthConstant.SCOPE_ALL.equals(left) || AuthConstant.SCOPE_ALL.equals(right)
                            ? AuthConstant.SCOPE_ALL : AuthConstant.SCOPE_SELF);
        }

        return CapabilitiesVO.builder()
                .roleCodes(authorizationMapper.roleCodes(userId))
                .permissionCodes(List.copyOf(scopes.keySet()))
                .dataScopes(scopes)
                .build();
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
        new RedisCache(cacheManager.getCache(CacheConstant.USER_AUTHZ), keys).schedule();
    }
}
