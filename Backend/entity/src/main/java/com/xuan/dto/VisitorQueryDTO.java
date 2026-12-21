package com.xuan.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.ToString;
import lombok.experimental.SuperBuilder;

import java.io.Serial;

/**
 * 访客原始清单仅向ALL后台提供，不接受任意排序。
 */
@Data
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode(callSuper = true)
@ToString(callSuper = true)
public class VisitorQueryDTO extends PageQueryDTO {

    @Serial
    private static final long serialVersionUID = 1L;

    // 国家
    @Size(min = 1, max = 64)
    private String country;

    // 省份
    @Size(min = 1, max = 64)
    private String province;

    // 城市
    @Size(min = 1, max = 64)
    private String city;

    // 是否拉黑
    @Min(0)
    @Max(1)
    private Integer isBlocked;
}
