package com.xuan.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;
import java.util.List;

/**
 * 手动排序请求参数对象 - 封装同一排序分组内目标顺序的完整 ID 列表
 * 包含按目标展示顺序排列的非空记录 ID 集合，用于后台拖拽排序或手动重排接口
 */
@Data
@NoArgsConstructor
public class ManualOrderDTO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 按目标顺序排列的完整记录 ID 列表（非空，且每项不可为空白）
     */
    @NotEmpty
    private List<@NotBlank String> ids;
}
