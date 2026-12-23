package com.xuan.dto;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.AccessLevel;
import lombok.Data;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.io.Serial;
import java.io.Serializable;
import java.util.Map;

/**
 * 系统配置写入请求参数对象 - 封装后台全量更新指定系统配置项的提交参数
 * 包含配置值映射、配置描述及公开可见标记，内部配置值由各配置键固定字段规则校验，不开放任意系统参数，适用于后台更新系统配置接口
 */
@Data
@NoArgsConstructor
public class ConfigWriteDTO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 配置值键值对映射（结构由对应配置键规则校验）
     */
    @NotNull
    private Map<String, Object> configValue;

    /**
     * 配置描述（可传空清空，最长 255 位）
     */
    @Size(max = 255)
    private String description;

    /**
     * 是否公开（0-否 1-是）
     */
    @NotNull
    @Min(0)
    @Max(1)
    private Integer isPublic;

    /**
     * 标记请求中是否显式传入配置描述字段
     */
    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    private boolean descriptionPresent;

    /**
     * 设置描述，空白内容按 null 处理。
     *
     * @param value 请求传入的描述
     */
    public void setDescription(String value) {
        descriptionPresent = true;
        description = value == null || value.strip().isEmpty() ? null : value.strip();
    }

    /**
     * description 可清空，但不能漏传。
     *
     * @return 完整替换时必须显式提供的字段是否齐全
     */
    @AssertTrue(message = "{validation.descriptionReopen}")
    public boolean isCompleteReplace() {
        return descriptionPresent;
    }
}
