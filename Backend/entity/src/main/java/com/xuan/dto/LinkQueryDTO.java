package com.xuan.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.ToString;
import lombok.experimental.SuperBuilder;

import java.io.Serial;

/**
 * 后台按友链名称、网址、状态、来源和申请人筛选。
 */
@Data
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode(callSuper = true)
@ToString(callSuper = true)
public class LinkQueryDTO extends KeywordPageQueryDTO {

    @Serial
    private static final long serialVersionUID = 1L;

    // 状态
    @Min(0)
    @Max(2)
    private Integer status;

    // 来源
    @Pattern(regexp = "APPLICATION|ADMIN")
    private String source;

    // 申请人ID
    private String applicantId;
}
