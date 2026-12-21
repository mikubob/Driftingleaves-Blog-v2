package com.xuan.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.ToString;
import lombok.experimental.SuperBuilder;

import java.io.Serial;

/**
 * 后台友链列表和详情附带来源及当前申请人。
 */
@Data
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode(callSuper = true)
@ToString(callSuper = true)
public class AdminLinkVO extends LinkVO {

    @Serial
    private static final long serialVersionUID = 1L;

    // 友链来源
    private String source;

    // 申请人信息
    private UserSummaryVO applicant;
}
