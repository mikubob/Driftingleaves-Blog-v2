package com.xuan.dto;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.experimental.SuperBuilder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 批量操作只接收显式选择的 ID。
 */
@Data
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
public class BatchIdsDTO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    // 选中ID列表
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

    private boolean isIdValid(String id) {
        try {
            long value = Long.parseLong(id);
            return value > 0 && Long.toString(value).equals(id);
        } catch (NumberFormatException error) {
            return false;
        }
    }
}
