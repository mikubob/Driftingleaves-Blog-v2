package com.xuan.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.ToString;
import lombok.experimental.SuperBuilder;

import java.io.Serial;

/**
 * 后台文章查询条件。作者筛选只能缩小当前用户有权查询的范围。
 */
@Data
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode(callSuper = true)
@ToString(callSuper = true)
public class AdminArticleQueryDTO extends KeywordPageQueryDTO {

    @Serial
    private static final long serialVersionUID = 1L;

    // 分类ID
    private String categoryId;

    // 标签ID
    private String tagId;

    // 作者ID
    private String authorId;

    // 状态
    @Min(0)
    @Max(2)
    private Integer status;

    // 可见性
    @Min(1)
    @Max(2)
    private Integer visibility;

    // 回收站筛选标记
    @Builder.Default
    @Min(0)
    @Max(1)
    private Integer trash = 0;

    /**
     * 设置回收站标记，传入 null 时使用 0。
     *
     * @param trash 请求传入的回收站标记
     */
    public void setTrash(Integer trash) {
        this.trash = trash == null ? 0 : trash;
    }
}
