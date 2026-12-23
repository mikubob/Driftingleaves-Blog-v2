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
 * 后台文章查询请求参数对象 - 封装后台文章列表的多条件分页筛选条件
 * 继承关键词分页查询参数，包含分类、标签、作者、状态、可见性及回收站标记；作者筛选只能缩小当前用户有权查询的范围，适用于后台文章分页查询接口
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

    /**
     * 分类 ID
     */
    private String categoryId;

    /**
     * 标签 ID
     */
    private String tagId;

    /**
     * 作者 ID
     */
    private String authorId;

    /**
     * 文章状态（取值范围 0-2）
     */
    @Min(0)
    @Max(2)
    private Integer status;

    /**
     * 可见性（取值范围 1-2，1-公开 2-私密）
     */
    @Min(1)
    @Max(2)
    private Integer visibility;

    /**
     * 回收站筛选标记（0-正常文章 1-回收站文章，默认 0）
     */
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
