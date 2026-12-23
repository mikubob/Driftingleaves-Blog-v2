package com.xuan.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.ToString;
import lombok.experimental.SuperBuilder;

import java.io.Serial;

/**
 * 后台友链视图对象 - 用于封装返回给前端的后台友链列表与详情数据
 * 继承基础友链展示字段，额外补充友链来源与当前申请人摘要信息，适用于后台友链管理与审核场景。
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

    /**
     * 友链来源
     */
    private String source;

    /**
     * 当前申请人信息
     */
    private UserSummaryVO applicant;
}
