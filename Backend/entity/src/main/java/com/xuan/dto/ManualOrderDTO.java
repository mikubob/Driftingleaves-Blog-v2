package com.xuan.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;

import java.util.List;

/**
 * 保存同一排序范围内的完整 ID 顺序。
 *
 * @param ids 按目标顺序排列的完整 ID 列表
 */
public record ManualOrderDTO(@NotEmpty List<@NotBlank String> ids) {
}
