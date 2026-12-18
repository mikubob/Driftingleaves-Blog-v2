package com.xuan.aspect;

import com.xuan.entity.SysOperationLog;
import com.xuan.mapper.OperationLogMapper;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.SQLException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.Semaphore;

/**
 * 异步保存失败日志，在原事务回滚后使用新事务，不传递请求、Sa-Token 或原事务信息。
 */
@Component
public class FailureAuditWriter {

    private static final System.Logger LOGGER = System.getLogger(FailureAuditWriter.class.getName());
    private static final int MAX_CONCURRENT_WRITES = 32;

    private final ExecutorService executor;
    private final OperationLogMapper operationLogMapper;
    private final TransactionTemplate transaction;
    private final Semaphore permits;

    /**
     * 初始化失败日志写入器，使用专用线程池与并发信号量，只接收已去掉敏感信息的记录。
     *
     * @param executor 专用任务执行器
     * @param operationLogMapper 操作日志数据访问接口
     * @param manager 审计事务管理器
     */
    public FailureAuditWriter(@Qualifier("auditExecutor") ExecutorService executor,
            OperationLogMapper operationLogMapper, PlatformTransactionManager manager) {
        this.executor = executor;
        this.operationLogMapper = operationLogMapper;
        this.transaction = new TransactionTemplate(manager);
        this.transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.permits = new Semaphore(MAX_CONCURRENT_WRITES);
    }

    /**
     * 提交失败日志任务，必须等原事务结束；限制并发写入上限，日志写入失败时记录脱敏的原因。
     *
     * @param log 不含请求对象、凭据、原始异常或其他可变业务对象的审计记录
     * @return 可观察的写入完成结果；写入失败不改变原业务错误
     */
    public CompletableFuture<Void> write(SysOperationLog log) {
        try {
            // shortcut: 失败审计在进程内排队，要求跨宕机可靠投递时改用持久化任务。
            return CompletableFuture.runAsync(() -> {
                // 1. 拿到并发名额后才开始写入，等待被中断时保留中断状态。
                try {
                    permits.acquire();
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    LOGGER.log(System.Logger.Level.ERROR, "失败审计写入被中断，未保存该记录");
                    throw new IllegalStateException("失败审计写入被中断", interrupted);
                }
                // 2. 用独立事务保存失败日志，写入失败时只记录操作标识和原因类型。
                try {
                    transaction.executeWithoutResult(status -> operationLogMapper.insertLog(log));
                } catch (RuntimeException exception) {
                    Throwable cause = NestedExceptionUtils.getMostSpecificCause(exception);
                    String sqlState = cause instanceof SQLException sql ? sql.getSQLState() : null;
                    LOGGER.log(System.Logger.Level.ERROR,
                            "失败审计写入失败，操作={0}，资源={1}，目标id={2}，原因类型={3}，SQLState={4}",
                            log.getOperationType(), log.getOperationTarget(), log.getTargetId(),
                            cause.getClass().getName(), sqlState);
                    throw exception;
                } finally {
                    // 3. 写入成功或失败都要归还并发名额。
                    permits.release();
                }
            }, executor);
        } catch (RejectedExecutionException exception) {
            LOGGER.log(System.Logger.Level.ERROR, "审计执行器已关闭，未接受失败记录");
            return CompletableFuture.failedFuture(exception);
        }
    }
}
