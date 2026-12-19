package com.xuan.security;

import com.xuan.constant.AuthConstant;
import com.xuan.constant.ErrorCodeConstant;
import com.xuan.constant.MessageConstant;
import com.xuan.exception.BusinessException;
import com.xuan.integration.SessionManager;
import com.xuan.mapper.UserMapper;
import com.xuan.service.IUserService;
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

/** 检查后台加锁顺序和等锁后的权限复核。 */
class AdminGuardTest {

    private static final String UPDATE = "blog:article:update";
    private final UserMapper users = mock(UserMapper.class);
    private final IUserService accounts = mock(IUserService.class);
    private final SessionManager sessions = mock(SessionManager.class);
    private final AuthorizationProvider permissions = mock(AuthorizationProvider.class);
    private final AdminGuard guard = new AdminGuard(users, accounts, sessions, permissions);

    @BeforeEach
    void setup() {
        when(sessions.currentUserId()).thenReturn(7L);
        when(accounts.requireCurrent()).thenReturn(7L);
        when(sessions.currentToken()).thenReturn("test-session");
        when(permissions.requireScope(7L, AuthConstant.PERM_ADMIN_ACCESS)).thenReturn(AuthConstant.SCOPE_SELF);
        when(permissions.requireScope(7L, UPDATE)).thenReturn(AuthConstant.SCOPE_ALL);
    }

    @Test
    void locksActorBeforeTargetAndChecksBothTimes() {
        Runnable target = mock(Runnable.class);
        Object row = new Object();
        assertSame(row, guard.lockResource(UPDATE, true, () -> {
            target.run();
            return row;
        }, "文章不存在"));

        InOrder order = inOrder(users, accounts, sessions, permissions, target);
        order.verify(users).lockById(7L);
        verifyAccess(order);
        order.verify(target).run();
        verifyAccess(order);
    }

    private void verifyAccess(InOrder order) {
        order.verify(accounts).requireCurrent();
        order.verify(sessions).requireActive("test-session", 7L);
        order.verify(permissions).requireScope(7L, AuthConstant.PERM_ADMIN_ACCESS);
        order.verify(permissions).requireScope(7L, UPDATE);
    }

    @Test
    void returnsActorOrScopeAfterLock() {
        assertEquals(7L, guard.lockActorAndRequireAll(UPDATE));
        when(permissions.requireScope(7L, UPDATE)).thenReturn(AuthConstant.SCOPE_SELF);
        assertEquals(AuthConstant.SCOPE_SELF, guard.lockActorAndRequireScope(UPDATE));
        assertEquals(42L, guard.lockResource(UPDATE, false, () -> 42L, "文章不存在"));
    }

    @Test
    void invalidSessionStopsBeforePermissionsAndTarget() {
        BusinessException expired = new BusinessException(401, ErrorCodeConstant.UNAUTHENTICATED, MessageConstant.LOGIN_REQUIRED);
        doThrow(expired).when(sessions).requireActive("test-session", 7L);
        assertSame(expired, assertThrows(BusinessException.class,
                () -> guard.lockResource(UPDATE, false, () -> fail("不应锁目标"), "文章不存在")));
        verify(users).lockById(7L);
        verifyNoInteractions(permissions);
    }

    @Test
    void lostAllScopeTakesPriorityOverMissingTarget() {
        when(permissions.requireScope(7L, UPDATE)).thenReturn(AuthConstant.SCOPE_ALL, AuthConstant.SCOPE_SELF);
        BusinessException error = assertThrows(BusinessException.class,
                () -> guard.lockResource(UPDATE, true, () -> null, "文章不存在"));
        assertEquals(403, error.getStatus());
        assertEquals(ErrorCodeConstant.FORBIDDEN, error.getCode());
        assertEquals(MessageConstant.MANAGE_ALL_FORBIDDEN, error.getMessage());
    }

    @Test
    void missingTargetAfterSuccessfulRecheck() {
        BusinessException error = assertThrows(BusinessException.class,
                () -> guard.lockResource(UPDATE, false, () -> null, "文章不存在"));
        assertEquals(404, error.getStatus());
        assertEquals(ErrorCodeConstant.NOT_FOUND, error.getCode());
        assertEquals("文章不存在", error.getMessage());
    }
}
