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
 * 操作日志服务接口 - 定义审计日志查询、批量清理及失败操作独立落库管理相关的业务操作方法
 * 涵盖操作类型字典、分页检索、详情查看与批量删除，后台严格禁止手动创建或篡改既有审计记录
 */
public interface IOperationLogService {

    /**
     * 查询系统支持的操作日志类型字典
     * 要求当前账号具备日志查询的 ALL 数据范围，按枚举声明顺序返回全部操作类型定义
     *
     * @return 按声明顺序排列的操作类型编码与名称列表
     */
    List<OperationLogTypeVO> listTypes();

    /**
     * 分页查询后台操作日志列表
     * 要求当前账号具备 ALL 数据范围，在同一只读事务中按时间区间及多维条件筛选日志摘要
     *
     * @param query 分页、时间范围及审计日志筛选条件
     * @return 不含大体积操作参数正文的日志分页结果
     */
    PageResult<OperationLogVO> listLogs(OperationLogQueryDTO query);

    /**
     * 根据日志 ID 查询操作日志详情
     * 要求当前账号具备 ALL 数据范围，返回完整审计基本信息及按需解析后的业务参数详情
     *
     * @param id 目标操作日志 ID
     * @return 包含已记录业务参数的操作日志详情视图
     */
    OperationLogDetailVO detail(long id);

    /**
     * 批量删除后台操作日志记录
     * 要求当前账号具备删除权限的 ALL 数据范围，核对删除条数，任一目标不存在则整批回滚
     *
     * @param ids 待删除的操作日志 ID 字符串列表
     */
    void deleteBatch(List<String> ids);

    /**
     * 在独立线程与新事务中异步写入失败操作审计日志
     * 采用 REQUIRES_NEW 传播级别隔离主业务事务回滚，并通过并发信号量保护数据库连接资源
     *
     * @param log 已完成敏感字段脱敏处理的失败操作日志实体
     * @return 表示异步失败审计写入任务的 CompletableFuture 对象
     */
    CompletableFuture<Void> writeFailure(SysOperationLog log);
}
