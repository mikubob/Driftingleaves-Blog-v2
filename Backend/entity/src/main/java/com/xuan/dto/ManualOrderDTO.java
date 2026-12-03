package com.xuan.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;

import java.util.List;

/** 保存同一排序范围内的完整id顺序。 */
public record ManualOrderDTO(@NotEmpty List<@NotBlank String> ids) {
}
