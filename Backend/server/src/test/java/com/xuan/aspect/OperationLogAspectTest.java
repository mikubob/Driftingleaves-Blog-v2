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

/** 验证批量操作写入的日志类型码和结果码。 */
class OperationLogAspectTest {

    private final OperationLogMapper mapper = mock(OperationLogMapper.class);
    private final IOperationLogService failures = mock(IOperationLogService.class);
    private final OperationLogAspect aspect = new OperationLogAspect(mapper, failures,
            mock(SessionUtils.class), new AuthProperties(), Clock.systemUTC(), JsonMapper.builder().build());

    /** 开启日志切面所需的事务同步。 */
    @BeforeEach
    void setUp() {
        TransactionSynchronizationManager.setActualTransactionActive(true);
        TransactionSynchronizationManager.initSynchronization();
    }

    /** 清理测试使用的事务状态。 */
    @AfterEach
    void clearTransaction() {
        TransactionSynchronizationManager.clear();
    }

    /** 批量删除只选一条时写入单条类型码。 */
    @Test
    void recordsSingleTypeForOneSelectedId() throws Throwable {
        assertRecordedType(List.of("12"), "delete");
    }

    /** 批量删除选中多条时保留批量类型码。 */
    @Test
    void recordsBatchTypeForSeveralSelectedIds() throws Throwable {
        assertRecordedType(List.of("12", "13"), "batch-delete");
    }

    /** 通过业务方法的实际注解运行切面，核对传给 Mapper 的记录。 */
    private void assertRecordedType(List<String> ids, String expectedCode) throws Throwable {
        OperationLog annotation = OperationLogServiceImpl.class.getMethod("deleteBatch", List.class)
                .getAnnotation(OperationLog.class);
        ProceedingJoinPoint point = mock(ProceedingJoinPoint.class);
        MethodSignature signature = mock(MethodSignature.class);
        when(point.getSignature()).thenReturn(signature);
        when(signature.getParameterNames()).thenReturn(new String[]{"ids"});
        when(point.getArgs()).thenReturn(new Object[]{ids});

        aspect.around(point, annotation);

        ArgumentCaptor<SysOperationLog> recorded = ArgumentCaptor.forClass(SysOperationLog.class);
        verify(mapper).insertLog(recorded.capture());
        assertEquals(expectedCode, recorded.getValue().getOperationType());
        assertEquals(ids.size() == 1 ? 12L : null, recorded.getValue().getTargetId());
        assertEquals(1, recorded.getValue().getResult());
    }

    /** 事务回滚后才独立写失败日志，保留业务字段，过滤凭据和异常原文。 */
    @Test
    void failureRecordsOnlyAllowedFieldsAfterRollback() throws Throwable {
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

        assertThrows(IllegalStateException.class, () -> aspect.around(point, annotation));
        verifyNoInteractions(mapper, failures);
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
