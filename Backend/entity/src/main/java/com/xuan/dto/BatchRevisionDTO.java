package com.xuan.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.SuperBuilder;

import java.io.Serial;
import java.io.Serializable;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 单条和多条共用的资源选择，不能自动去重或截断。
 */
@Data
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
public class BatchRevisionDTO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    // 选中的批量项列表
    @NotNull
    @Size(min = 1, max = 100)
    private List<@NotNull @Valid BatchItemDTO> items;

    /**
     * 重复目标会使版本和结果对应不清，因此在入口拒绝。
     *
     * @return 各列表内的 ID 是否没有重复
     */
    @AssertTrue(message = "{validation.duplicateRecords}")
    public boolean isUnique() {
        if (items == null) {
            return true;
        }
        Set<String> seen = new HashSet<String>();
        for (BatchItemDTO item : items) {
            if (item != null && !seen.add(item.getId())) {
                return false;
            }
        }
        return true;
    }
}
