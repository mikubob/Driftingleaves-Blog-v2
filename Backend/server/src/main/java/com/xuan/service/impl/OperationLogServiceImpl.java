package com.xuan.service.impl;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.xuan.annotation.OperationLog;
import com.xuan.constant.ErrorCodeConstant;
import com.xuan.constant.MessageConstant;
import com.xuan.dto.OperationLogQueryDTO;
import com.xuan.entity.SysOperationLog;
import com.xuan.enumeration.OperationLogType;
import com.xuan.exception.BusinessException;
import com.xuan.handler.AdminGuard;
import com.xuan.mapper.OperationLogMapper;
import com.xuan.result.PageResult;
import com.xuan.service.IOperationLogService;
import com.xuan.utils.BatchUtils;
import com.xuan.utils.IdUtils;
import com.xuan.utils.QueryTimeUtils;
import com.xuan.vo.OperationLogDetailVO;
import com.xuan.vo.OperationLogTypeVO;
import com.xuan.vo.OperationLogVO;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.Semaphore;

/** 操作日志服务实现类，分别校验查询和删除权限。 */
@Service
public class OperationLogServiceImpl implements IOperationLogService {

    private final OperationLogMapper operationLogMapper;
    private final AdminGuard adminGuard;
    private final JsonMapper jsonMapper;
    private final ExecutorService virtualTaskExecutor;
    private final PlatformTransactionManager transactionManager;
    private final Semaphore permits = new Semaphore(32);
    private static final System.Logger LOGGER = System.getLogger(OperationLogServiceImpl.class.getName());

    public OperationLogServiceImpl(
            OperationLogMapper operationLogMapper,
            AdminGuard adminGuard,
            JsonMapper jsonMapper,
            @Qualifier("virtualTaskExecutor") ExecutorService virtualTaskExecutor,
            PlatformTransactionManager transactionManager) {
        this.operationLogMapper = operationLogMapper;
        this.adminGuard = adminGuard;
        this.jsonMapper = jsonMapper;
        this.virtualTaskExecutor = virtualTaskExecutor;
        this.transactionManager = transactionManager;
    }

    /** 查询当前可记录的操作类型。 */
    @Override
    public List<OperationLogTypeVO> listTypes() {
        adminGuard.requireAll("sys:log:query");
        return Arrays.stream(OperationLogType.values())
                .map(type -> new OperationLogTypeVO(type.getCode(), type.getLabel()))
                .toList();
    }

    /** 分页查询后台操作日志。 */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PageResult<OperationLogVO> listLogs(OperationLogQueryDTO query) {
        // 1. 检查查询权限和时间范围。
        adminGuard.requireAll("sys:log:query");
        LocalDateTime begin = QueryTimeUtils.parse(query.getBegin());
        LocalDateTime end = QueryTimeUtils.parse(query.getEnd());
        QueryTimeUtils.requireRange(begin, end);

        // 2. 解析筛选条件，分页查询操作日志。
        Page<OperationLogVO> page = new Page<>(query.getPage(), query.getPageSize());
        Long userId = IdUtils.parse(query.getUserId());
        Long targetId = IdUtils.parse(query.getTargetId());
        IPage<OperationLogVO> result = operationLogMapper.logPage(page, query,
                userId, targetId, begin, end);
        return PageResult.from(result);
    }

    /** 查询操作日志详情，按需解析操作数据。 */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public OperationLogDetailVO detail(long id) {
        // 1. 核对全量查询权限并读取日志
        adminGuard.requireAll("sys:log:query");
        SysOperationLog row = required(operationLogMapper.selectById(id));
        // 2. 仅在存在操作数据时解析详情
        Map<String, Object> data = null;
        if (row.getOperationData() != null) {
            data = jsonMapper.readValue(row.getOperationData(), new TypeReference<Map<String, Object>>() { });
        }

        return OperationLogDetailVO.builder()
                .logId(row.getLogId())
                .userId(row.getUserId())
                .operationType(row.getOperationType())
                .operationTarget(row.getOperationTarget())
                .targetId(row.getTargetId())
                .permissionCode(row.getPermissionCode())
                .result(row.getResult())
                .errorMessage(row.getErrorMessage())
                .ipAddress(row.getIpAddress())
                .operationTime(row.getOperationTime())
                .operationData(data)
                .build();
    }

    /** 批量删除操作日志，核对删除数量，缺失时整批回滚。 */
    @Override
    @Transactional
    @OperationLog(type = OperationLogType.BATCH_DELETE, target = "sys:log", permission = "sys:log:delete")
    public void deleteBatch(List<String> ids) {
        List<Long> sorted = BatchUtils.ids(ids);
        adminGuard.requireAll("sys:log:delete");
        BatchUtils.requireCount(sorted, operationLogMapper.deleteByIds(sorted), MessageConstant.AUDIT_LOG_NOT_FOUND);
    }

    /** 检查日志是否存在，调用前须先校验权限。 */
    private SysOperationLog required(SysOperationLog row) {
        if (row == null) {
            throw new BusinessException(HttpStatus.NOT_FOUND.value(), ErrorCodeConstant.NOT_FOUND,
                    MessageConstant.AUDIT_LOG_NOT_FOUND);
        }
        return row;
    }

    /** 失败审计在独立线程与事务中写入，避免随业务回滚。 */
    @Override
    public CompletableFuture<Void> writeFailure(SysOperationLog log) {
        try {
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
                    TransactionTemplate transaction = new TransactionTemplate(transactionManager);
                    transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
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
            }, virtualTaskExecutor);
        } catch (RejectedExecutionException exception) {
            LOGGER.log(System.Logger.Level.ERROR, "审计执行器已关闭，未接受失败记录");
            return CompletableFuture.failedFuture(exception);
        }
    }
}
