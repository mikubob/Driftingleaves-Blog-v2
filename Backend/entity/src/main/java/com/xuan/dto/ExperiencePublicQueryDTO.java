package com.xuan.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.ToString;
import lombok.experimental.SuperBuilder;

import java.io.Serial;

/**
 * 公开经历只允许按类型筛选。
 */
@Data
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode(callSuper = true)
@ToString(callSuper = true)
public class ExperiencePublicQueryDTO extends PageQueryDTO {

    @Serial
    private static final long serialVersionUID = 1L;

    // 经历类型
    @Min(0)
    @Max(2)
    private Integer experienceType;
}
