package com.xuan.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.xuan.dto.OperationLogQueryDTO;
import com.xuan.entity.SysOperationLog;
import com.xuan.vo.OperationLogVO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;

/**
 * 操作日志数据访问接口 - 定义系统审计操作日志数据的持久化操作方法
 * 继承自 MyBatis-Plus 的 BaseMapper，提供多条件审计日志分页检索以及容忍已删除操作者的日志写入操作
 */
@Mapper
public interface OperationLogMapper extends BaseMapper<SysOperationLog> {

    /**
     * 分页查询操作日志列表，列表不返回操作参数正文。
     *
     * @param page 分页参数
     * @param query 操作类型、目标类别和执行结果
     * @param user 操作者用户 ID，可为空
     * @param target 操作目标 ID，可为空
     * @param begin 开始时间，包含边界，可为空
     * @param end 结束时间，不含边界，可为空
     * @return 操作日志分页结果
     */
    IPage<OperationLogVO> logPage(IPage<OperationLogVO> page,
            @Param("query") OperationLogQueryDTO query,
            @Param("user") Long user,
            @Param("target") Long target,
            @Param("begin") LocalDateTime begin,
            @Param("end") LocalDateTime end);

    /**
     * 写日志时关联操作者，已删除的账号只保留空引用。
     *
     * @param log 操作日志实体
     * @return 受影响行数
     */
    int insertLog(SysOperationLog log);
}
