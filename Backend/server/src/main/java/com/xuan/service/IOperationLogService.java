package com.xuan.service;

import com.xuan.dto.OperationLogQueryDTO;
import com.xuan.entity.SysOperationLog;
import com.xuan.result.PageResult;
import com.xuan.vo.OperationLogDetailVO;
import com.xuan.vo.OperationLogTypeVO;
import com.xuan.vo.OperationLogVO;

import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * 操作日志业务接口，后台只能查询和清理，不能创建或编辑。
 */
public interface IOperationLogService {

    /**
     * 查询操作类型字典，需要日志查询的 ALL 范围。
     *
     * @return 按声明顺序排列的操作类型及名称
     */
    List<OperationLogTypeVO> listTypes();

    /**
     * 分页查询后台操作日志，需要 ALL 范围，按指定字段筛选。
     *
     * @param query 分页、时间范围和日志筛选条件
     * @return 不含操作参数正文的日志分页
     */
    PageResult<OperationLogVO> listLogs(OperationLogQueryDTO query);

    /**
     * 根据 ID 查询操作日志详情，需要 ALL 范围，返回操作基本信息及已记录的完整业务参数。
     *
     * @param id 操作日志 ID
     * @return 包含已记录业务参数的日志详情
     */
    OperationLogDetailVO detail(long id);

    /**
     * 批量删除操作日志，要求删除权限为 ALL，任一目标校验失败则整批回滚。
     *
     * @param ids 待删除的日志 ID
     */
    void deleteBatch(List<String> ids);

    /** 在独立事务中记录已脱敏的失败操作。 */
    CompletableFuture<Void> writeFailure(SysOperationLog log);
}
