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

/**
 * 后台权限复核处理器 - 在业务写操作与敏感查询前实时复核管理员身份、会话活性与数据范围
 * 绕过请求级与 Redis 授权缓存直查实时状态，确保账号禁用、会话撤销或角色收回后立即阻断未完成的敏感操作，并在查库前先验权避免探测资源存在性。
 */
@Component
@RequiredArgsConstructor
public class AdminGuard {

    /**
     * 用户服务，用于校验当前登录用户账号状态
     */
    private final IUserService userService;

    /**
     * 会话管理工具类，用于校验当前令牌在 Redis 中的实时活性
     */
    private final SessionUtils sessionUtils;

    /**
     * 授权查询组件，用于直查数据库确认实时权限数据范围
     */
    private final AuthorizationProvider authorizationProvider;

    /**
     * 复核当前管理员身份、活跃会话与后台入口权限，并返回指定权限的数据范围
     *
     * @param permission 待校验的业务权限码
     * @return 当前用户在该权限下的数据范围（ALL 或 SELF）
     */
    public String requireScope(String permission) {
        return authorizationProvider.requireScope(requireActor(), permission);
    }

    /**
     * 要求当前操作者具备指定权限的全部数据范围（ALL）
     * 若仅具备本人数据范围或未授权，抛出 403 禁止访问异常。
     *
     * @param permission 待校验的业务权限码
     * @return 校验通过的当前管理员用户 ID
     */
    public long requireAll(String permission) {
        // 1. 复核操作者账号、会话与后台基础访问权限
        long actor = requireActor();

        // 2. 校验目标权限必须具备 ALL 全局数据范围
        if (!AuthConstant.SCOPE_ALL.equals(authorizationProvider.requireScope(actor, permission))) {
            throw new BusinessException(HttpStatus.FORBIDDEN.value(), ErrorCodeConstant.FORBIDDEN,
                    MessageConstant.MANAGE_ALL_FORBIDDEN);
        }
        return actor;
    }

    /**
     * 先执行权限复核再加载目标资源，防止无权用户通过 404/403 差异探测资源是否存在
     *
     * @param permission 待校验的业务权限码
     * @param all 是否强制要求 ALL 全局数据范围
     * @param query 目标资源查询函数
     * @param notFoundMessage 资源不存在时的 404 提示文案
     * @param <T> 资源类型
     * @return 查询到的非空目标资源
     */
    public <T> T requireResource(String permission, boolean all, Supplier<T> query, String notFoundMessage) {
        // 1. 先按要求的数据范围完成权限复核
        if (all) {
            requireAll(permission);
        } else {
            requireScope(permission);
        }

        // 2. 权限通过后再读取资源，为空则统一返回 404
        T resource = query.get();
        if (resource == null) {
            throw new BusinessException(HttpStatus.NOT_FOUND.value(), ErrorCodeConstant.NOT_FOUND, notFoundMessage);
        }
        return resource;
    }

    /**
     * 实时校验当前操作者的账号启用状态、原会话令牌有效性以及后台基础入口权限
     *
     * @return 校验通过的操作者用户 ID
     */
    private long requireActor() {
        // 1. 校验用户账号有效且未被禁用
        long actor = userService.requireCurrent();

        // 2. 核对当前令牌在服务端仍处于活跃状态且归属该用户
        sessionUtils.requireActive(sessionUtils.currentToken(), actor);

        // 3. 实时直查数据库确认仍拥有后台访问入口权限
        authorizationProvider.requireScope(actor, AuthConstant.PERM_ADMIN_ACCESS);
        return actor;
    }
}
