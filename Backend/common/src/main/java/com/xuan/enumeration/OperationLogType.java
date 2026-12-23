package com.xuan.enumeration;

import lombok.Getter;

/**
 * 操作日志类型枚举 - 定义后台审计日志支持的单条与批量操作类型字典
 * 枚举声明顺序同时用于后台日志筛选字典展示；批量操作仅选中单条记录时会自动降级记录为对应的单条类型。
 */
@Getter
public enum OperationLogType {

    /**
     * 新增单条记录
     */
    CREATE("create", "新增"),

    /**
     * 更新单条记录
     */
    UPDATE("update", "更新"),

    /**
     * 删除单条记录
     */
    DELETE("delete", "删除"),

    /**
     * 变更单条记录启用或业务状态
     */
    STATUS("status", "更新状态"),

    /**
     * 审核单条评论、留言或友链申请
     */
    REVIEW("review", "审核"),

    /**
     * 从回收站恢复单条记录
     */
    RESTORE("restore", "恢复"),

    /**
     * 永久清理单条回收站记录
     */
    PURGE("purge", "永久删除"),

    /**
     * 封禁单个访客或 IP
     */
    BLOCK("block", "封禁"),

    /**
     * 解除单个访客或 IP 封禁
     */
    UNBLOCK("unblock", "解封"),

    /**
     * 变更角色或用户的权限/菜单授权
     */
    GRANT("grant", "授权"),

    /**
     * 回复评论或留言
     */
    REPLY("reply", "回复"),

    /**
     * 上传媒体或附件文件
     */
    UPLOAD("upload", "上传"),

    /**
     * 手动调整列表展示排序
     */
    SORT_ORDER("sort-order", "调整排序"),

    /**
     * 强制撤销指定用户的登录会话
     */
    REVOKE_SESSIONS("revoke-sessions", "撤销会话"),

    /**
     * 批量变更记录状态
     */
    BATCH_STATUS("batch-status", "批量更新状态", STATUS),

    /**
     * 批量审核记录
     */
    BATCH_REVIEW("batch-review", "批量审核", REVIEW),

    /**
     * 批量从回收站恢复记录
     */
    BATCH_RESTORE("batch-restore", "批量恢复", RESTORE),

    /**
     * 批量删除记录
     */
    BATCH_DELETE("batch-delete", "批量删除", DELETE),

    /**
     * 批量永久清理回收站记录
     */
    BATCH_PURGE("batch-purge", "批量永久删除", PURGE),

    /**
     * 批量封禁访客或 IP
     */
    BATCH_BLOCK("batch-block", "批量封禁", BLOCK),

    /**
     * 批量解除访客或 IP 封禁
     */
    BATCH_UNBLOCK("batch-unblock", "批量解封", UNBLOCK);

    /**
     * 存入数据库的英文操作类型编码
     */
    private final String code;

    /**
     * 后台审计界面展示的中文名称
     */
    private final String label;

    /**
     * 批量操作仅选中一条记录时映射的单条操作类型；单条操作指向自身
     */
    private final OperationLogType singleType;

    /**
     * 构造单条操作日志类型枚举项
     *
     * @param code  操作类型存储编码
     * @param label 后台展示中文名称
     */
    OperationLogType(String code, String label) {
        this.code = code;
        this.label = label;
        this.singleType = this;
    }

    /**
     * 构造批量操作日志类型枚举项并绑定对应的单条操作类型
     *
     * @param code       操作类型存储编码
     * @param label      后台展示中文名称
     * @param singleType 仅操作单条记录时降级使用的单条操作类型
     */
    OperationLogType(String code, String label, OperationLogType singleType) {
        this.code = code;
        this.label = label;
        this.singleType = singleType;
    }
}
