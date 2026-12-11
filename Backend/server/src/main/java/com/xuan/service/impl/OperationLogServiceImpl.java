package com.xuan.service.impl;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.xuan.annotation.OperationLog;
import com.xuan.constant.ErrorCode;
import com.xuan.dto.OperationLogQueryDTO;
import com.xuan.entity.SysOperationLog;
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
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * 查询与清理分别使用独立权限，清理自身也要留一条新日志。
 */
@Service
@RequiredArgsConstructor
public class OperationLogServiceImpl extends ServiceImpl<OperationLogMapper, SysOperationLog> implements IOperationLogService {

    // 批量接口只选一条时，切面去掉 batch- 前缀，字典要包含这两种记录值。
    private static final List<OperationLogTypeVO> LOG_TYPES = List.of(
            new OperationLogTypeVO("create", "新增", "success"),
            new OperationLogTypeVO("update", "更新", "primary"),
            new OperationLogTypeVO("delete", "删除", "danger"),
            new OperationLogTypeVO("status", "更新状态", "primary"),
            new OperationLogTypeVO("review", "审核", "warning"),
            new OperationLogTypeVO("restore", "恢复", "success"),
            new OperationLogTypeVO("purge", "永久删除", "danger"),
            new OperationLogTypeVO("block", "封禁", "warning"),
            new OperationLogTypeVO("unblock", "解封", "success"),
            new OperationLogTypeVO("grant", "授权", "primary"),
            new OperationLogTypeVO("reply", "回复", "primary"),
            new OperationLogTypeVO("upload", "上传", "success"),
            new OperationLogTypeVO("sort-order", "调整排序", "primary"),
            new OperationLogTypeVO("revoke-sessions", "撤销会话", "warning"),
            new OperationLogTypeVO("batch-status", "批量更新状态", "primary"),
            new OperationLogTypeVO("batch-review", "批量审核", "warning"),
            new OperationLogTypeVO("batch-restore", "批量恢复", "success"),
            new OperationLogTypeVO("batch-delete", "批量删除", "danger"),
            new OperationLogTypeVO("batch-purge", "批量永久删除", "danger"),
            new OperationLogTypeVO("batch-block", "批量封禁", "warning"),
            new OperationLogTypeVO("batch-unblock", "批量解封", "success"));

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
        authorizationProvider.requireScope(actor, "admin:access");
        if (!"ALL".equals(authorizationProvider.requireScope(actor, "sys:log:" + operation))) {
            throw new BusinessException(403, ErrorCode.FORBIDDEN, "当前账号没有管理全部记录的权限，请联系管理员授权。");
        }
    }

    /**
     * 权限检查通过后才报告不存在。
     */
    private SysOperationLog required(SysOperationLog row) {
        if (row == null) {
            throw new BusinessException(404, ErrorCode.NOT_FOUND, "日志不存在");
        }
        return row;
    }

    /**
     * 批量删除操作日志，先加锁并检查全部目标，任一失败则整批回滚。
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @OperationLog(type = "batch-delete", target = "sys:log", permission = "sys:log:delete")
    public void deleteBatch(List<String> ids) {
        var sorted = BatchUtils.ids(ids);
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
