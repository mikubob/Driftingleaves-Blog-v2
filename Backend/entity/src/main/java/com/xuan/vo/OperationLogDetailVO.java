package com.xuan.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;
import java.util.Map;

/**
 * 操作日志详情视图对象 - 用于封装返回给前端的后台操作日志明细数据
 * 包含日志基础信息、执行结果及服务端白名单摘要字段（当前仅记录基本信息），适用于后台审计日志详情查看场景
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class OperationLogDetailVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 日志ID
     */
    private Long logId;

    /**
     * 操作用户ID
     */
    private Long userId;

    /**
     * 操作类型编码
     */
    private String operationType;

    /**
     * 操作目标类型
     */
    private String operationTarget;

    /**
     * 操作目标ID
     */
    private Long targetId;

    /**
     * 触发操作的权限编码
     */
    private String permissionCode;

    /**
     * 操作执行结果
     */
    private Integer result;

    /**
     * 操作失败时的错误信息
     */
    private String errorMessage;

    /**
     * 操作来源IP地址
     */
    private String ipAddress;

    /**
     * 操作执行时间
     */
    private LocalDateTime operationTime;

    /**
     * 服务端白名单过滤后的操作数据摘要详情
     */
    private Map<String, Object> operationData;
}
