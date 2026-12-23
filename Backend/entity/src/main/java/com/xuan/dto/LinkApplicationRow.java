package com.xuan.dto;

import com.xuan.entity.BlogFriendLink;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.ToString;
import lombok.experimental.SuperBuilder;

import java.io.Serial;

/**
 * 友链申请联表查询行对象 - 封装带申请人用户 ID 的友链加锁查询结果
 * 继承友链实体，补充申请人用户 ID 字段，用于行锁读取时核对关联申请账号
 */
@Data
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode(callSuper = true)
@ToString(callSuper = true)
public class LinkApplicationRow extends BlogFriendLink {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 申请人用户 ID
     */
    private Long applicantId;
}
