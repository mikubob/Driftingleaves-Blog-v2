package com.xuan.security;

import com.xuan.constant.AuthConstant;
import com.xuan.constant.ErrorCodeConstant;
import com.xuan.constant.MessageConstant;
import com.xuan.exception.BusinessException;
import com.xuan.integration.SessionManager;
import com.xuan.mapper.UserMapper;
import com.xuan.service.IUserService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.util.function.Supplier;

/**
 * 复核后台操作权限。加锁方法由业务服务在写事务内调用，先锁操作者再锁目标。
 */
@Component
@RequiredArgsConstructor
public class AdminGuard {

    private final UserMapper userMapper;
    private final IUserService userService;
    private final SessionManager sessionManager;
    private final AuthorizationProvider authorizationProvider;

    /**
     * 检查账号、原会话和后台入口权限，返回操作的数据范围。
     *
     * @param permission 操作权限码
     * @return ALL 或 SELF，调用方按范围限制资源归属
     */
    public String requireScope(String permission) {
        return authorizationProvider.requireScope(requireActor(), permission);
    }

    /**
     * 要求操作者拥有全部数据的操作权限。
     *
     * @param permission 操作权限码
     * @return 当前操作者 ID
     */
    public long requireAll(String permission) {
        long actor = requireActor();
        if (!AuthConstant.SCOPE_ALL.equals(authorizationProvider.requireScope(actor, permission))) {
            throw new BusinessException(HttpStatus.FORBIDDEN.value(), ErrorCodeConstant.FORBIDDEN,
                    MessageConstant.MANAGE_ALL_FORBIDDEN);
        }
        return actor;
    }

    /**
     * 锁定操作者后复核全部数据权限，返回操作者 ID。
     *
     * @param permission 操作权限码
     * @return 当前操作者 ID
     */
    public long lockActorAndRequireAll(String permission) {
        userMapper.lockById(sessionManager.currentUserId());
        return requireAll(permission);
    }

    /**
     * 锁定操作者后复核权限，返回当前数据范围。
     *
     * @param permission 操作权限码
     * @return ALL 或 SELF
     */
    public String lockActorAndRequireScope(String permission) {
        userMapper.lockById(sessionManager.currentUserId());
        return requireScope(permission);
    }

    /**
     * 先锁操作者并鉴权，再锁目标。等锁期间会话或授权可能失效，复核通过后才能透露目标是否存在。
     *
     * @param permission 操作权限码
     * @param requireAll 是否要求全部数据权限
     * @param lockAction 锁定并读取目标，目标不存在时返回 null
     * @param notFoundMessage 目标不存在时的提示
     * @return 已锁定的目标
     */
    public <T> T lockResource(String permission, boolean requireAll, Supplier<T> lockAction, String notFoundMessage) {
        // 1. 锁定操作人并检查权限
        userMapper.lockById(sessionManager.currentUserId());
        checkPermission(permission, requireAll);
        // 2. 锁定资源后再次确认权限
        T resource = lockAction.get();
        checkPermission(permission, requireAll);
        if (resource == null) {
            throw new BusinessException(HttpStatus.NOT_FOUND.value(), ErrorCodeConstant.NOT_FOUND, notFoundMessage);
        }
        return resource;
    }

    /** 实时检查账号、原会话和后台入口权限。 */
    private long requireActor() {
        long actor = userService.requireCurrent();
        sessionManager.requireActive(sessionManager.currentToken(), actor);
        authorizationProvider.requireScope(actor, AuthConstant.PERM_ADMIN_ACCESS);
        return actor;
    }

    /** 目标加锁前后使用相同的数据范围要求。 */
    private void checkPermission(String permission, boolean requireAll) {
        if (requireAll) {
            requireAll(permission);
            return;
        }
        requireScope(permission);
    }
}
