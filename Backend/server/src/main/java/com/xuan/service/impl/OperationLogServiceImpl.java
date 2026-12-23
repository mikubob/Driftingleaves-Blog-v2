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

/**
 * 操作日志服务实现类
 * 提供审计日志查询和批量删除，失败记录在独立事务中写入，避免随业务回滚。
 */
@Service
public class OperationLogServiceImpl implements IOperationLogService {

    /**
     * 操作日志数据访问层，用于查询、插入与批量删除审计记录
     */
    private final OperationLogMapper operationLogMapper;

    /**
     * 后台权限守卫，用于校验操作日志的查询与删除权限
     */
    private final AdminGuard adminGuard;

    /**
     * JSON 序列化工具，用于反序列化日志详情中的操作扩展数据
     */
    private final JsonMapper jsonMapper;

    /**
     * 虚拟线程执行器，用于异步执行失败审计日志的独立写库任务
     */
    private final ExecutorService virtualTaskExecutor;

    /**
     * Spring 事务管理器，用于为失败审计写入创建独立新事务
     */
    private final PlatformTransactionManager transactionManager;

    /**
     * 失败审计异步写入并发信号量，限制同时落库的任务数以保护数据库连接池
     */
    private final Semaphore permits = new Semaphore(32);

    /**
     * 系统日志记录器，用于记录异步失败审计写入中断、异常或执行器拒绝等告警信息
     */
    private static final System.Logger LOGGER = System.getLogger(OperationLogServiceImpl.class.getName());

    /**
     * 构造操作日志服务实例并注入持久化、权限与异步事务执行依赖
     *
     * @param operationLogMapper 操作日志数据访问层
     * @param adminGuard 后台权限守卫
     * @param jsonMapper JSON 序列化工具
     * @param virtualTaskExecutor 虚拟线程任务执行器
     * @param transactionManager 事务管理器
     */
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

    /**
     * 查询系统当前支持记录的全部操作日志类型
     *
     * @return 操作类型编码与中文标签列表
     */
    @Override
    public List<OperationLogTypeVO> listTypes() {
        adminGuard.requireAll("sys:log:query");
        return Arrays.stream(OperationLogType.values())
                .map(type -> new OperationLogTypeVO(type.getCode(), type.getLabel()))
                .toList();
    }

    /**
     * 分页查询后台操作日志
     * 在只读事务内校验全量查询权限与起止时间范围后执行多条件筛选
     *
     * @param query 分页与多条件筛选参数
     * @return 操作日志分页结果
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PageResult<OperationLogVO> listLogs(OperationLogQueryDTO query) {
        // 1. 校验日志全量查询权限，并解析校验起止时间范围
        adminGuard.requireAll("sys:log:query");
        LocalDateTime begin = QueryTimeUtils.parse(query.getBegin());
        LocalDateTime end = QueryTimeUtils.parse(query.getEnd());
        QueryTimeUtils.requireRange(begin, end);

        // 2. 解析用户与目标资源 ID 筛选条件，执行分页查询并封装结果
        Page<OperationLogVO> page = new Page<>(query.getPage(), query.getPageSize());
        Long userId = IdUtils.parse(query.getUserId());
        Long targetId = IdUtils.parse(query.getTargetId());
        IPage<OperationLogVO> result = operationLogMapper.logPage(page, query,
                userId, targetId, begin, end);
        return PageResult.from(result);
    }

    /**
     * 查询单条操作日志详情并按需解析操作快照数据
     *
     * @param id 操作日志 ID
     * @return 包含操作详情数据的日志视图
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public OperationLogDetailVO detail(long id) {
        // 1. 校验全量查询权限并读取日志主记录，不存在时返回 404
        adminGuard.requireAll("sys:log:query");
        SysOperationLog row = required(operationLogMapper.selectById(id));

        // 2. 仅在存在扩展操作数据时反序列化为键值映射
        Map<String, Object> data = null;
        if (row.getOperationData() != null) {
            data = jsonMapper.readValue(row.getOperationData(), new TypeReference<Map<String, Object>>() { });
        }

        // 3. 组装并返回日志详情视图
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

    /**
     * 批量删除操作日志
     * 校验全量删除权限并核对实际删除行数，缺失任意目标记录时抛出异常触发整批回滚
     *
     * @param ids 待删除的操作日志 ID 列表
     */
    @Override
    @Transactional
    @OperationLog(type = OperationLogType.BATCH_DELETE, target = "sys:log", permission = "sys:log:delete")
    public void deleteBatch(List<String> ids) {
        // 1. 解析并排序待删除 ID，校验操作日志全量删除权限
        List<Long> sorted = BatchUtils.ids(ids);
        adminGuard.requireAll("sys:log:delete");

        // 2. 执行批量删除并核对删除条数，缺失目标时整批回滚
        BatchUtils.requireCount(sorted, operationLogMapper.deleteByIds(sorted), MessageConstant.AUDIT_LOG_NOT_FOUND);
    }

    /**
     * 校验操作日志记录是否存在，调用前须先完成权限校验
     *
     * @param row 查询到的操作日志记录
     * @return 非空的操作日志记录
     */
    private SysOperationLog required(SysOperationLog row) {
        if (row == null) {
            throw new BusinessException(HttpStatus.NOT_FOUND.value(), ErrorCodeConstant.NOT_FOUND,
                    MessageConstant.AUDIT_LOG_NOT_FOUND);
        }
        return row;
    }

    /**
     * 在独立虚拟线程与独立事务中异步写入失败审计日志
     * 与业务事务解耦，确保主业务回滚后仍能保留失败审计痕迹，并通过信号量限制并发写库压力
     *
     * @param log 待落库的失败操作日志实体
     * @return 异步写入任务 Future
     */
    @Override
    public CompletableFuture<Void> writeFailure(SysOperationLog log) {
        try {
            return CompletableFuture.runAsync(() -> {
                // 1. 获取并发写入名额，等待被中断时恢复线程中断标记并放弃写入
                try {
                    permits.acquire();
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    LOGGER.log(System.Logger.Level.ERROR, "失败审计写入被中断，未保存该记录");
                    throw new IllegalStateException("失败审计写入被中断", interrupted);
                }

                // 2. 开启 REQUIRES_NEW 独立事务落库失败审计，异常时仅记录脱敏后的操作标识与错误类型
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
                    // 3. 无论落库成功或失败均归还并发信号量名额
                    permits.release();
                }
            }, virtualTaskExecutor);
        } catch (RejectedExecutionException exception) {
            LOGGER.log(System.Logger.Level.ERROR, "审计执行器已关闭，未接受失败记录");
            return CompletableFuture.failedFuture(exception);
        }
    }
}
