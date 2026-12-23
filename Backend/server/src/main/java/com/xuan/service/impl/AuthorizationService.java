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

/**
 * 用户授权服务实现类
 * 合并用户各角色的权限和数据范围，授权变更提交后清除受影响用户的缓存。
 */
@Service
@RequiredArgsConstructor
public class AuthorizationService {

    /**
     * 授权数据访问接口，用于查询用户角色与权限授权记录
     */
    private final AuthorizationMapper authorizationMapper;

    /**
     * Spring 缓存管理器，用于获取用户授权缓存并调度提交后清理
     */
    private final CacheManager cacheManager;

    /**
     * 加载用户的有效角色、权限码及数据范围
     * 仅在缓存未命中时于同一只读事务快照中回源查询，并对同一权限码的多个数据范围按最宽范围（ALL 优先于 SELF）合并
     *
     * @param userId 用户 ID
     * @return 用户授权能力视图
     */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    @Cacheable(cacheNames = CacheConstant.USER_AUTHZ, key = "#userId", unless = "#result == null")
    public CapabilitiesVO loadCapabilities(long userId) {
        // 1. 查询用户全部权限授权，按权限码合并数据范围（任一授权为 ALL 则取 ALL，否则为 SELF）
        Map<String, String> scopes = new TreeMap<>();
        for (AuthorizationMapper.Grant grant : authorizationMapper.grants(userId)) {
            scopes.merge(grant.getPermissionCode(), grant.getDataScope(),
                    (left, right) -> AuthConstant.SCOPE_ALL.equals(left) || AuthConstant.SCOPE_ALL.equals(right)
                            ? AuthConstant.SCOPE_ALL : AuthConstant.SCOPE_SELF);
        }

        // 2. 组装角色编码列表、权限码集合及对应的数据范围映射返回
        return CapabilitiesVO.builder()
                .roleCodes(authorizationMapper.roleCodes(userId))
                .permissionCodes(List.copyOf(scopes.keySet()))
                .dataScopes(scopes)
                .build();
    }

    /**
     * 在授权变更事务提交后清理单个用户的权限缓存
     * 若当前不在活跃事务中，则立即执行缓存失效
     *
     * @param userId 受影响的用户 ID
     */
    public void evictAfterCommit(long userId) {
        evictAfterCommit(List.of(userId));
    }

    /**
     * 在授权变更事务提交后批量清理多个用户的权限缓存
     * 去重后逐个调度失效，单个键清理失败不影响其余用户
     *
     * @param userIds 受影响的用户 ID 集合
     */
    public void evictAfterCommit(Collection<Long> userIds) {
        if (userIds == null || userIds.isEmpty()) {
            return;
        }
        // 1. 过滤空值并去重，确保每个用户只触发一次缓存清理
        var keys = userIds.stream().filter(Objects::nonNull).distinct().toList();

        // 2. 注册事务提交后的缓存失效任务
        new RedisCache(cacheManager.getCache(CacheConstant.USER_AUTHZ), keys).schedule();
    }
}
