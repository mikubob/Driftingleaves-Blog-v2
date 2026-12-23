package com.xuan.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 系统操作日志实体类 - 表示管理后台的关键操作审计记录信息
 * 映射 sys_operation_log 表，仅由服务端自动写入且不支持编辑；完整业务参数快照仅限具备日志查询权限的 ALL 范围管理员读取
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@TableName("sys_operation_log")
public class SysOperationLog implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 主键，数据库生成的审计日志ID
     */
    @TableId(value = "log_id", type = IdType.AUTO)
    private Long logId;

    /**
     * 操作人用户ID，操作前从有效会话中读取；账号被物理删除后由外键置为 NULL
     */
    @TableField("user_id")
    private Long userId;

    /**
     * 服务端声明的操作类型，如 create、update、delete、grant
     */
    @TableField("operation_type")
    private String operationType;

    /**
     * 服务端声明的操作目标模块或资源名称
     */
    @TableField("operation_target")
    private String operationTarget;

    /**
     * 目标资源主键ID，从明确请求参数或创建结果中提取；批量操作或无数字ID时可为 NULL
     */
    @TableField("target_id")
    private Long targetId;

    /**
     * 本次操作校验过的权限编码快照，仅用于审计记录，不产生实际授权作用
     */
    @TableField("permission_code")
    private String permissionCode;

    /**
     * 操作当时的业务参数快照（JSON 格式），不包含登录凭据、密钥或文件内容；历史日志可为 NULL
     */
    @TableField("operation_data")
    private String operationData;

    /**
     * 操作执行结果：0-失败，1-成功
     */
    @TableField("result")
    private Integer result;

    /**
     * 失败时的脱敏错误码或摘要，仅记录白名单内的固定错误码，不保存原始异常堆栈
     */
    @TableField("error_message")
    private String errorMessage;

    /**
     * 操作来源IP地址，从可信代理链提取并整理为统一格式
     */
    @TableField("ip_address")
    private String ipAddress;

    /**
     * 操作发起时间（UTC）
     */
    @TableField("operation_time")
    private LocalDateTime operationTime;
}
