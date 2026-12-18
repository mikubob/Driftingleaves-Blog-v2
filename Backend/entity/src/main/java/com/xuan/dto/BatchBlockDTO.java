package com.xuan.dto;

import jakarta.validation.constraints.AssertTrue;
import lombok.AccessLevel;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.experimental.SuperBuilder;

import java.io.Serial;

/**
 * 批量封禁请求。截止时间必须显式提交，传入 null 表示永久封禁。
 */
@Data
@SuperBuilder
@NoArgsConstructor
@EqualsAndHashCode(callSuper = true)
public class BatchBlockDTO extends BatchRevisionDTO {

    @Serial
    private static final long serialVersionUID = 1L;

    // 拉黑截止时间
    private String blockedUntil;

    // 是否显式传入字段
    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    private boolean supplied;

    /**
     * 区分明确的永久限制与漏传字段。
     *
     * @param value 请求传入的封禁截止时间
     */
    public void setBlockedUntil(String value) {
        supplied = true;
        blockedUntil = value;
    }

    /**
     * 防止漏填结束时间被误当作永久封禁。
     *
     * @return 是否显式提交了封禁截止时间
     */
    @AssertTrue(message = "{validation.blockEndRequired}")
    public boolean isComplete() {
        return supplied;
    }
}
