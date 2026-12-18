package com.xuan.enumeration;

import lombok.Getter;

/** 定义操作日志类型，声明顺序用于后台类型字典。 */
@Getter
public enum OperationLogType {

    CREATE("create", "新增"),
    UPDATE("update", "更新"),
    DELETE("delete", "删除"),
    STATUS("status", "更新状态"),
    REVIEW("review", "审核"),
    RESTORE("restore", "恢复"),
    PURGE("purge", "永久删除"),
    BLOCK("block", "封禁"),
    UNBLOCK("unblock", "解封"),
    GRANT("grant", "授权"),
    REPLY("reply", "回复"),
    UPLOAD("upload", "上传"),
    SORT_ORDER("sort-order", "调整排序"),
    REVOKE_SESSIONS("revoke-sessions", "撤销会话"),
    BATCH_STATUS("batch-status", "批量更新状态", STATUS),
    BATCH_REVIEW("batch-review", "批量审核", REVIEW),
    BATCH_RESTORE("batch-restore", "批量恢复", RESTORE),
    BATCH_DELETE("batch-delete", "批量删除", DELETE),
    BATCH_PURGE("batch-purge", "批量永久删除", PURGE),
    BATCH_BLOCK("batch-block", "批量封禁", BLOCK),
    BATCH_UNBLOCK("batch-unblock", "批量解封", UNBLOCK);

    /** 操作类型编码。 */
    private final String code;
    /** 后台展示名称。 */
    private final String label;
    /** 批量只选一条时记为对应的单条类型，单条操作仍记为自身。 */
    private final OperationLogType singleType;

    /** 定义单条操作的存储编码、名称。 */
    OperationLogType(String code, String label) {
        this.code = code;
        this.label = label;
        this.singleType = this;
    }

    /** 定义批量操作及其对应的单条操作。 */
    OperationLogType(String code, String label, OperationLogType singleType) {
        this.code = code;
        this.label = label;
        this.singleType = singleType;
    }
}
