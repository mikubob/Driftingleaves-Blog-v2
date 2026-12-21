package com.xuan.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;
import java.util.List;

/** 保存同一排序范围内的完整 ID 顺序。 */
@Data
@NoArgsConstructor
public class ManualOrderDTO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /** 按目标顺序排列的完整 ID 列表。 */
    @NotEmpty
    private List<@NotBlank String> ids;
}
