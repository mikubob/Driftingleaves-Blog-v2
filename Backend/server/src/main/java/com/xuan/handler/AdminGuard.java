package com.xuan.handler;

import com.xuan.constant.AuthConstant;
import com.xuan.constant.ErrorCodeConstant;
import com.xuan.constant.MessageConstant;
import com.xuan.exception.BusinessException;
import com.xuan.service.IUserService;
import com.xuan.utils.SessionUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.util.function.Supplier;

/** 复核后台操作权限。 */
@Component
@RequiredArgsConstructor
public class AdminGuard {

    private final IUserService userService;
    private final SessionUtils sessionUtils;
    private final AuthorizationProvider authorizationProvider;

    /** 检查账号、原会话和后台入口权限，返回操作的数据范围。 */
    public String requireScope(String permission) {
        return authorizationProvider.requireScope(requireActor(), permission);
    }

    /** 要求操作者拥有全部数据的操作权限。 */
    public long requireAll(String permission) {
        long actor = requireActor();
        if (!AuthConstant.SCOPE_ALL.equals(authorizationProvider.requireScope(actor, permission))) {
            throw new BusinessException(HttpStatus.FORBIDDEN.value(), ErrorCodeConstant.FORBIDDEN,
                    MessageConstant.MANAGE_ALL_FORBIDDEN);
        }
        return actor;
    }

    /** 先检查权限，再读取资源，避免向无权用户泄露资源是否存在。 */
    public <T> T requireResource(String permission, boolean all, Supplier<T> query, String notFoundMessage) {
        if (all) {
            requireAll(permission);
        } else {
            requireScope(permission);
        }
        T resource = query.get();
        if (resource == null) {
            throw new BusinessException(HttpStatus.NOT_FOUND.value(), ErrorCodeConstant.NOT_FOUND, notFoundMessage);
        }
        return resource;
    }

    /** 实时检查账号、原会话和后台入口权限。 */
    private long requireActor() {
        long actor = userService.requireCurrent();
        sessionUtils.requireActive(sessionUtils.currentToken(), actor);
        authorizationProvider.requireScope(actor, AuthConstant.PERM_ADMIN_ACCESS);
        return actor;
    }
}
