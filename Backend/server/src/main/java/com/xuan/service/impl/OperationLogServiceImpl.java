package com.xuan.service.impl;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.xuan.annotation.OperationLog;
import com.xuan.constant.AccessManagementMessages;
import com.xuan.constant.AuthMessages;
import com.xuan.constant.DataScope;
import com.xuan.constant.ErrorCode;
import com.xuan.constant.PermissionCodes;
import com.xuan.dto.OperationLogQueryDTO;
import com.xuan.entity.SysOperationLog;
import com.xuan.enumeration.OperationLogType;
import com.xuan.exception.BusinessException;
import com.xuan.mapper.OperationLogMapper;
import com.xuan.mapper.UserMapper;
import com.xuan.result.PageResult;
import com.xuan.security.AuthorizationProvider;
import com.xuan.service.IOperationLogService;
import com.xuan.service.IUserService;
import com.xuan.session.SessionManager;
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
 * 查询与清理分别使用独立权限，清理自身也要留一条新日志。
 */
@Service
@RequiredArgsConstructor
public class OperationLogServiceImpl extends ServiceImpl<OperationLogMapper, SysOperationLog> implements IOperationLogService {

    private static final List<OperationLogTypeVO> LOG_TYPES = Arrays.stream(OperationLogType.values())
            .map(type -> new OperationLogTypeVO(type.getCode(), type.getLabel(), type.getTone()))
            .toList();

    private final OperationLogMapper operationLogMapper;
    private final UserMapper userMapper;
    private final IUserService userService;
    private final SessionManager sessionManager;
    private final AuthorizationProvider authorizationProvider;
    private final JsonMapper jsonMapper;

    /** 查询当前可记录的操作类型。 */
    @Override
    public List<OperationLogTypeVO> listTypes() {
        requireAdmin("query");
        return LOG_TYPES;
    }

    /**
     * 分页查询后台操作日志。
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PageResult<OperationLogVO> listLogs(OperationLogQueryDTO query) {
        requireAdmin("query");
        LocalDateTime begin = QueryTimeUtils.parse(query.getBegin());
        LocalDateTime end = QueryTimeUtils.parse(query.getEnd());
        QueryTimeUtils.requireRange(begin, end);
        return PageResult.from(operationLogMapper.logPage(new Page<>(query.getPage(), query.getPageSize()), query,
                IdUtils.parse(query.getUserId()), IdUtils.parse(query.getTargetId()), begin, end));
    }

    /**
     * 根据id查询操作日志详情及版本。
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public OperationLogDetailVO detail(long id) {
        requireAdmin("query");
        SysOperationLog row = required(operationLogMapper.selectById(id));
        Map<String, Object> data = row.getOperationData() == null ? null
                : jsonMapper.readValue(row.getOperationData(), new TypeReference<Map<String, Object>>() { });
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
     * 检查本次日志操作权限，查询范围不能代替删除范围，SELF 不能当作 ALL。
     */
    private void requireAdmin(String operation) {
        long actor = userService.requireCurrent();
        sessionManager.requireActive(sessionManager.currentToken(), actor);
        authorizationProvider.requireScope(actor, PermissionCodes.ADMIN_ACCESS);
        if (!DataScope.ALL.equals(authorizationProvider.requireScope(actor, "sys:log:" + operation))) {
            throw new BusinessException(HttpStatus.FORBIDDEN.value(), ErrorCode.FORBIDDEN, AuthMessages.MANAGE_ALL_FORBIDDEN);
        }
    }

    /**
     * 权限检查通过后才报告不存在。
     */
    private SysOperationLog required(SysOperationLog row) {
        if (row == null) {
            throw new BusinessException(HttpStatus.NOT_FOUND.value(), ErrorCode.NOT_FOUND, AccessManagementMessages.AUDIT_LOG_NOT_FOUND);
        }
        return row;
    }

    /**
     * 批量删除操作日志，先加锁并检查全部目标，任一失败则整批回滚。
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @OperationLog(type = OperationLogType.BATCH_DELETE, target = "sys:log", permission = "sys:log:delete")
    public void deleteBatch(List<String> ids) {
        List<Long> sorted = BatchUtils.ids(ids);
        for (long id : sorted) {
            userMapper.lockById(sessionManager.currentUserId());
            requireAdmin("delete");
            SysOperationLog row = operationLogMapper.lockById(id);
            requireAdmin("delete");
            required(row);
        }
        for (long id : sorted) {
            operationLogMapper.deleteById(id);
        }
    }

}
