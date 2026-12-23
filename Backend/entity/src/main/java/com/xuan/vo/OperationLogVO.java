package com.xuan.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 操作日志列表视图对象 - 用于封装返回给前端的后台操作日志列表行数据
 * 包含操作人、操作类型、目标、结果及 IP 等基础审计信息（列表不展开操作摘要，也不返回请求体或内部异常），适用于后台操作日志分页列表场景
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class OperationLogVO implements Serializable {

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
     * 批量操作时的选中条数（大整数字符串化）
     */
    private String selectedCount;
}
