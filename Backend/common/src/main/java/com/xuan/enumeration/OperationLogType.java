package com.xuan.enumeration;

import lombok.Getter;

/** 定义操作日志类型，声明顺序用于后台类型字典。 */
@Getter
public enum OperationLogType {

    CREATE("create", "新增", "success"),
    UPDATE("update", "更新", "primary"),
    DELETE("delete", "删除", "danger"),
    STATUS("status", "更新状态", "primary"),
    REVIEW("review", "审核", "warning"),
    RESTORE("restore", "恢复", "success"),
    PURGE("purge", "永久删除", "danger"),
    BLOCK("block", "封禁", "warning"),
    UNBLOCK("unblock", "解封", "success"),
    GRANT("grant", "授权", "primary"),
    REPLY("reply", "回复", "primary"),
    UPLOAD("upload", "上传", "success"),
    SORT_ORDER("sort-order", "调整排序", "primary"),
    REVOKE_SESSIONS("revoke-sessions", "撤销会话", "warning"),
    BATCH_STATUS("batch-status", "批量更新状态", STATUS),
    BATCH_REVIEW("batch-review", "批量审核", REVIEW),
    BATCH_RESTORE("batch-restore", "批量恢复", RESTORE),
    BATCH_DELETE("batch-delete", "批量删除", DELETE),
    BATCH_PURGE("batch-purge", "批量永久删除", PURGE),
    BATCH_BLOCK("batch-block", "批量封禁", BLOCK),
    BATCH_UNBLOCK("batch-unblock", "批量解封", UNBLOCK);

    private final String code;
    private final String label;
    private final String tone;
    /** 批量只选一条时记为对应的单条类型，单条操作仍记为自身。 */
    private final OperationLogType singleType;

    /** 定义单条操作的存储编码、名称和显示颜色。 */
    OperationLogType(String code, String label, String tone) {
        this.code = code;
        this.label = label;
        this.tone = tone;
        this.singleType = this;
    }

    /** 定义批量操作，显示颜色与对应的单条操作一致。 */
    OperationLogType(String code, String label, OperationLogType singleType) {
        this.code = code;
        this.label = label;
        this.tone = singleType.getTone();
        this.singleType = singleType;
    }
}
