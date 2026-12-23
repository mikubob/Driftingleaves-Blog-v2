package com.xuan.handler;

import com.xuan.constant.AuthConstant;
import com.xuan.constant.ErrorCodeConstant;
import com.xuan.constant.MessageConstant;
import com.xuan.exception.BusinessException;
import com.xuan.service.IUserService;
import com.xuan.utils.SessionUtils;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.fail;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 后台权限守卫测试类 - 验证 AdminGuard 的鉴权执行顺序与数据范围边界行为
 * 覆盖先鉴权再读取目标资源、会话失效短路拦截、ALL 范围优先于 404 判定，以及目标不存在返回 404 等场景
 */
class AdminGuardTest {

    private static final String UPDATE = "blog:article:update";
    private final IUserService accounts = mock(IUserService.class);
    private final SessionUtils sessions = mock(SessionUtils.class);
    private final AuthorizationProvider permissions = mock(AuthorizationProvider.class);
    private final AdminGuard guard = new AdminGuard(accounts, sessions, permissions);

    /**
     * 初始化默认当前管理员、活跃会话与权限范围替身行为
     */
    @BeforeEach
    void setup() {
        when(accounts.requireCurrent()).thenReturn(7L);
        when(sessions.currentToken()).thenReturn("test-session");
        when(permissions.requireScope(7L, AuthConstant.PERM_ADMIN_ACCESS)).thenReturn(AuthConstant.SCOPE_SELF);
        when(permissions.requireScope(7L, UPDATE)).thenReturn(AuthConstant.SCOPE_ALL);
    }

    /**
     * 验证按顺序完成账号、会话与权限校验后再加载目标资源，且目标权限只校验一次
     */
    @Test
    void checksAccessOnceBeforeReadingTarget() {
        // 1. 准备目标资源加载回调并执行守卫校验
        Runnable target = mock(Runnable.class);
        Object row = new Object();
        assertSame(row, guard.requireResource(UPDATE, true, () -> {
            target.run();
            return row;
        }, "文章不存在"));

        // 2. 验证账号 -> 会话 -> 入口权限 -> 目标权限 -> 加载资源的严格调用顺序
        InOrder order = inOrder(accounts, sessions, permissions, target);
        verifyAccess(order);
        order.verify(target).run();
        verify(permissions).requireScope(7L, UPDATE);
    }

    /**
     * 校验后台鉴权前置步骤按既定顺序依次执行
     *
     * @param order Mockito 顺序校验器
     */
    private void verifyAccess(InOrder order) {
        order.verify(accounts).requireCurrent();
        order.verify(sessions).requireActive("test-session", 7L);
        order.verify(permissions).requireScope(7L, AuthConstant.PERM_ADMIN_ACCESS);
        order.verify(permissions).requireScope(7L, UPDATE);
    }

    /**
     * 验证 requireAll 返回当前操作人 ID，requireScope 返回对应数据范围，且非 ALL 要求时允许读取资源
     */
    @Test
    void returnsActorOrScope() {
        assertEquals(7L, guard.requireAll(UPDATE));
        when(permissions.requireScope(7L, UPDATE)).thenReturn(AuthConstant.SCOPE_SELF);
        assertEquals(AuthConstant.SCOPE_SELF, guard.requireScope(UPDATE));
        assertEquals(42L, guard.requireResource(UPDATE, false, () -> 42L, "文章不存在"));
    }

    /**
     * 验证会话已失效时立即抛出 401 异常，短路后续权限校验与目标资源读取
     */
    @Test
    void invalidSessionStopsBeforePermissionsAndTarget() {
        BusinessException expired = new BusinessException(401, ErrorCodeConstant.UNAUTHENTICATED, MessageConstant.LOGIN_REQUIRED);
        doThrow(expired).when(sessions).requireActive("test-session", 7L);
        assertSame(expired, assertThrows(BusinessException.class,
                () -> guard.requireResource(UPDATE, false, () -> fail("不应读取目标"), "文章不存在")));
        verifyNoInteractions(permissions);
    }

    /**
     * 验证要求 ALL 范围但当前仅为 SELF 时优先抛出 403，避免泄露目标资源是否存在
     */
    @Test
    void lostAllScopeTakesPriorityOverMissingTarget() {
        when(permissions.requireScope(7L, UPDATE)).thenReturn(AuthConstant.SCOPE_SELF);
        BusinessException error = assertThrows(BusinessException.class,
                () -> guard.requireResource(UPDATE, true, () -> null, "文章不存在"));
        assertEquals(403, error.getStatus());
        assertEquals(ErrorCodeConstant.FORBIDDEN, error.getCode());
        assertEquals(MessageConstant.MANAGE_ALL_FORBIDDEN, error.getMessage());
    }

    /**
     * 验证权限校验通过后目标加载器返回空时抛出 404 NOT_FOUND 及对应提示信息
     */
    @Test
    void missingTargetAfterSuccessfulRecheck() {
        BusinessException error = assertThrows(BusinessException.class,
                () -> guard.requireResource(UPDATE, false, () -> null, "文章不存在"));
        assertEquals(404, error.getStatus());
        assertEquals(ErrorCodeConstant.NOT_FOUND, error.getCode());
        assertEquals("文章不存在", error.getMessage());
    }
}
