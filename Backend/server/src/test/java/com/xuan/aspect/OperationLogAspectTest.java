package com.xuan.aspect;

import com.xuan.annotation.OperationLog;
import com.xuan.dto.AdminUserCreateDTO;
import com.xuan.entity.SysOperationLog;
import com.xuan.mapper.OperationLogMapper;
import com.xuan.properties.AuthProperties;
import com.xuan.service.IOperationLogService;
import com.xuan.service.impl.OperationLogServiceImpl;
import com.xuan.utils.SessionUtils;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.reflect.MethodSignature;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 操作日志切面测试类 - 验证 OperationLogAspect 切面的日志记录核心逻辑与边界行为
 * 覆盖批量操作单条/多条类型码归类、事务同步提交、以及事务回滚后脱敏记录失败日志等场景
 */
class OperationLogAspectTest {

    private final OperationLogMapper mapper = mock(OperationLogMapper.class);
    private final IOperationLogService failures = mock(IOperationLogService.class);
    private final OperationLogAspect aspect = new OperationLogAspect(mapper, failures,
            mock(SessionUtils.class), new AuthProperties(), Clock.systemUTC(), JsonMapper.builder().build());

    /**
     * 开启操作日志切面依赖的事务同步环境
     */
    @BeforeEach
    void setUp() {
        TransactionSynchronizationManager.setActualTransactionActive(true);
        TransactionSynchronizationManager.initSynchronization();
    }

    /**
     * 清理当前线程绑定的事务同步状态
     */
    @AfterEach
    void clearTransaction() {
        TransactionSynchronizationManager.clear();
    }

    /**
     * 验证批量删除仅选中单条记录时，日志降级记录为单条删除类型码
     */
    @Test
    void recordsSingleTypeForOneSelectedId() throws Throwable {
        assertRecordedType(List.of("12"), "delete");
    }

    /**
     * 验证批量删除选中多条记录时，保留批量删除类型码
     */
    @Test
    void recordsBatchTypeForSeveralSelectedIds() throws Throwable {
        assertRecordedType(List.of("12", "13"), "batch-delete");
    }

    /**
     * 通过业务方法的真实注解驱动日志切面执行，并校验写入 Mapper 的日志记录
     *
     * @param ids          批量操作的目标 ID 列表
     * @param expectedCode 预期写入的操作类型码
     */
    private void assertRecordedType(List<String> ids, String expectedCode) throws Throwable {
        // 1. 获取目标方法上的真实操作日志注解并构造切点替身
        OperationLog annotation = OperationLogServiceImpl.class.getMethod("deleteBatch", List.class)
                .getAnnotation(OperationLog.class);
        ProceedingJoinPoint point = mock(ProceedingJoinPoint.class);
        MethodSignature signature = mock(MethodSignature.class);
        when(point.getSignature()).thenReturn(signature);
        when(signature.getParameterNames()).thenReturn(new String[]{"ids"});
        when(point.getArgs()).thenReturn(new Object[]{ids});

        // 2. 执行环绕通知
        aspect.around(point, annotation);

        // 3. 捕获写入的日志实体并校验类型码、目标 ID 与成功状态
        ArgumentCaptor<SysOperationLog> recorded = ArgumentCaptor.forClass(SysOperationLog.class);
        verify(mapper).insertLog(recorded.capture());
        assertEquals(expectedCode, recorded.getValue().getOperationType());
        assertEquals(ids.size() == 1 ? 12L : null, recorded.getValue().getTargetId());
        assertEquals(1, recorded.getValue().getResult());
    }

    /**
     * 验证业务抛出异常且事务回滚后才独立写入失败日志，并保留允许字段、过滤敏感凭据与异常原文
     */
    @Test
    void failureRecordsOnlyAllowedFieldsAfterRollback() throws Throwable {
        // 1. 构造含敏感字段的请求参数与抛出异常的切点替身
        OperationLog annotation = OperationLogServiceImpl.class.getMethod("deleteBatch", List.class)
                .getAnnotation(OperationLog.class);
        ProceedingJoinPoint point = mock(ProceedingJoinPoint.class);
        MethodSignature signature = mock(MethodSignature.class);
        when(point.getSignature()).thenReturn(signature);
        when(signature.getParameterNames()).thenReturn(new String[]{"request", "sessionId"});
        AdminUserCreateDTO request = new AdminUserCreateDTO();
        request.setUsername("audit-test");
        request.setPassword("private-password");
        when(point.getArgs()).thenReturn(new Object[]{request, "private-token"});
        when(point.proceed()).thenThrow(new IllegalStateException("private-error"));

        // 2. 执行切面并确认异常原样抛出且事务回滚前尚未写入任何日志
        assertThrows(IllegalStateException.class, () -> aspect.around(point, annotation));
        verifyNoInteractions(mapper, failures);

        // 3. 触发事务回滚回调，校验失败日志已脱敏且仅保留允许记录的业务字段
        TransactionSynchronizationManager.getSynchronizations().getFirst()
                .afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK);
        ArgumentCaptor<SysOperationLog> recorded = ArgumentCaptor.forClass(SysOperationLog.class);
        verify(failures).writeFailure(recorded.capture());
        SysOperationLog log = recorded.getValue();
        assertTrue(log.getOperationData().contains("audit-test"));
        assertFalse(log.getOperationData().contains("private-"));
        assertFalse(log.getErrorMessage().contains("private-error"));
    }
}
