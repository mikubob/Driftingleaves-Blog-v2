package com.xuan.model;

/**
 * 排序页所需的记录字段。
 *
 * @param id 记录 ID
 * @param label 展示名称
 * @param sortOrder 排序权重
 */
public record ManualOrderRow(Long id, String label, int sortOrder) {
}
