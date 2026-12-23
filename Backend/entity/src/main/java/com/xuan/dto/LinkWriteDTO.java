package com.xuan.dto;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.groups.Default;
import lombok.AccessLevel;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.ToString;

import java.io.Serial;
import java.util.HashSet;
import java.util.Set;

/**
 * 友链写入请求参数对象 - 封装后台创建与全量编辑友链共用的提交参数
 * 继承友链申请资料参数，补充排序权重与申请人绑定字段；创建时可使用默认值，全量更新须显式提交全部字段，URL 的公开资源规则由入口业务统一检查，适用于后台友链新增基类与编辑接口
 */
@Data
@NoArgsConstructor
@EqualsAndHashCode(callSuper = true)
@ToString(callSuper = true)
public class LinkWriteDTO extends LinkApplicationDTO {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 排序权重（默认 0）
     */
    @NotNull
    private Integer sortOrder = 0;

    /**
     * 申请人用户 ID（可选，传 null 可显式解除绑定）
     */
    private Long applicantId;

    /**
     * 标记请求中是否显式传入申请人 ID 字段
     */
    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    private boolean applicantIdPresent;

    /**
     * 请求中显式提交的字段名集合，用于区分漏传和传入 null
     */
    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    private final Set<String> present = new HashSet<>();

    /**
     * 保存头像地址，记录字段是否提交。
     *
     * @param value 请求传入的头像地址
     */
    @Override
    public void setAvatar(String value) {
        present.add("avatar");
        super.setAvatar(value);
    }

    /**
     * 保存友站简介，记录字段是否提交。
     *
     * @param value 请求传入的描述
     */
    @Override
    public void setDescription(String value) {
        present.add("description");
        super.setDescription(value);
    }

    /**
     * 设置排序权重，并记录该字段已提交。
     *
     * @param value 请求传入的排序权重
     */
    public void setSortOrder(Integer value) {
        present.add("sortOrder");
        sortOrder = value;
    }

    /**
     * 区分保留原绑定和显式解除绑定。
     *
     * @param value 请求传入的申请人 ID
     */
    public void setApplicantId(Long value) {
        applicantIdPresent = true;
        applicantId = value;
    }

    /**
     * 判断请求是否包含申请人 ID字段。
     *
     * @return 是否显式提交了申请人 ID
     */
    public boolean hasApplicantId() {
        return applicantIdPresent;
    }

    /**
     * 可空字段也得显式传入，防止漏传时把现有资料覆盖掉。
     *
     * @return 完整替换时必须显式提供的字段是否齐全
     */
    @AssertTrue(groups = Update.class, message = "{validation.formReopen}")
    public boolean isCompleteReplace() {
        return present.size() == 3;
    }

    /**
     * 全量更新校验分组 - 要求显式提交所有可清空或带默认值的字段
     */
    public interface Update extends Default {
    }
}
