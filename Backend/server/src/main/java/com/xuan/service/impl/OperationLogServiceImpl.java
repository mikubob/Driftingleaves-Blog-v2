package com.xuan.service.impl;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.xuan.annotation.OperationLog;
import com.xuan.constant.ErrorCodeConstant;
import com.xuan.constant.MessageConstant;
import com.xuan.dto.OperationLogQueryDTO;
import com.xuan.entity.SysOperationLog;
import com.xuan.enumeration.OperationLogType;
import com.xuan.exception.BusinessException;
import com.xuan.mapper.OperationLogMapper;
import com.xuan.result.PageResult;
import com.xuan.security.AdminGuard;
import com.xuan.service.IOperationLogService;
import com.xuan.utils.BatchUtils;
import com.xuan.utils.IdUtils;
import com.xuan.utils.QueryTimeUtils;
import com.xuan.vo.OperationLogDetailVO;
import com.xuan.vo.OperationLogTypeVO;
import com.xuan.vo.OperationLogVO;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

/**
 * 操作日志服务实现类，分别校验查询和删除权限。
 * 批量删除与本次清理的审计日志在同一事务内提交。
 */
@Service
@RequiredArgsConstructor
public class OperationLogServiceImpl extends ServiceImpl<OperationLogMapper, SysOperationLog> implements IOperationLogService {

    private static final List<OperationLogTypeVO> LOG_TYPES = Arrays.stream(OperationLogType.values())
            .map(type -> new OperationLogTypeVO(type.getCode(), type.getLabel()))
            .toList();

    private final OperationLogMapper operationLogMapper;
    private final AdminGuard adminGuard;
    private final JsonMapper jsonMapper;

    /**
     * 查询当前可记录的操作类型。
     *
     * @return 按声明顺序排列的操作类型及名称
     */
    @Override
    public List<OperationLogTypeVO> listTypes() {
        adminGuard.requireAll("sys:log:query");
        return LOG_TYPES;
    }

    /**
     * 分页查询后台操作日志。
     *
     * @param query 分页、时间范围和日志筛选条件
     * @return 不含操作参数正文的日志分页
     */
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

    /**
     * 查询操作日志详情，按需解析操作数据。
     *
     * @param id 操作日志 ID
     * @return 包含已记录业务参数的日志详情
     */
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

    /**
     * 批量删除操作日志，先加锁并检查全部目标，任一失败则整批回滚。
     *
     * @param ids 待删除的日志 ID
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @OperationLog(type = OperationLogType.BATCH_DELETE, target = "sys:log", permission = "sys:log:delete")
    public void deleteBatch(List<String> ids) {
        // 锁定操作者并鉴权，按 ID 升序锁住整批目标，复核权限后再报告缺失。
        List<Long> sorted = BatchUtils.ids(ids);
        List<Long> locked = adminGuard.lockResource("sys:log:delete", true,
                () -> operationLogMapper.lockIds(sorted), MessageConstant.AUDIT_LOG_NOT_FOUND);
        if (locked.size() != sorted.size()) {
            throw new BusinessException(HttpStatus.NOT_FOUND.value(), ErrorCodeConstant.NOT_FOUND,
                    MessageConstant.AUDIT_LOG_NOT_FOUND);
        }
        operationLogMapper.deleteLocked(sorted);
    }

    /**
     * 检查日志是否存在，调用前须先校验权限。
     *
     * @param row 日志查询结果
     * @return 存在的操作日志
     */
    private SysOperationLog required(SysOperationLog row) {
        if (row == null) {
            throw new BusinessException(HttpStatus.NOT_FOUND.value(), ErrorCodeConstant.NOT_FOUND,
                    MessageConstant.AUDIT_LOG_NOT_FOUND);
        }
        return row;
    }
}
