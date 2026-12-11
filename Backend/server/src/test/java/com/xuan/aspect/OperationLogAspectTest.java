package com.xuan.aspect;

import com.xuan.annotation.OperationLog;
import com.xuan.audit.FailureAuditWriter;
import com.xuan.entity.SysOperationLog;
import com.xuan.mapper.OperationLogMapper;
import com.xuan.properties.AuthProperties;
import com.xuan.service.impl.OperationLogServiceImpl;
import com.xuan.session.SessionManager;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.reflect.MethodSignature;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 验证批量操作写入的日志类型码和结果码。 */
class OperationLogAspectTest {

    private final OperationLogMapper mapper = mock(OperationLogMapper.class);
    private final OperationLogAspect aspect = new OperationLogAspect(mapper, mock(FailureAuditWriter.class),
            mock(SessionManager.class), new AuthProperties(), Clock.systemUTC(), JsonMapper.builder().build());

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
        assertEquals(1, recorded.getValue().getResult());
    }
}
