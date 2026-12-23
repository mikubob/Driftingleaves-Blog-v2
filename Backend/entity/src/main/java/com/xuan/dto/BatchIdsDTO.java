package com.xuan.dto;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 批量 ID 请求参数对象 - 封装批量操作所选中的记录 ID 列表
 * 包含 1-100 条显式选择的字符串形式正整数 ID，并校验格式合法性与唯一性，作为各类批量删除或状态更新请求参数的基类
 */
@Data
@NoArgsConstructor
public class BatchIdsDTO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 选中的记录 ID 列表（1-100 项，要求为不带前导零的正整数字符串且不重复）
     */
    @NotNull
    @Size(min = 1, max = 100)
    private List<String> ids;

    /**
     * 逐项检查范围和唯一性，不接受数字、空值或前导零。
     *
     * @return 各项 ID 是否格式正确且没有重复
     */
    @AssertTrue(message = "{validation.invalidOrDuplicateRecords}")
    public boolean isValidIds() {
        if (ids == null) {
            return true;
        }
        Set<String> seen = new HashSet<String>();
        for (String id : ids) {
            if (!isIdValid(id) || !seen.add(id)) {
                return false;
            }
        }
        return true;
    }

    /**
     * 校验单个 ID 字符串是否为不带前导零的正整数。
     *
     * @param id 待校验的记录 ID 字符串
     * @return 是否为合法的正整数 ID 字符串
     */
    private boolean isIdValid(String id) {
        try {
            long value = Long.parseLong(id);
            return value > 0 && Long.toString(value).equals(id);
        } catch (NumberFormatException error) {
            return false;
        }
    }
}
