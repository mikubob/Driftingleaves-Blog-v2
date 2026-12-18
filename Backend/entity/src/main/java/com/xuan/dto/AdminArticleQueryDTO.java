package com.xuan.dto;

import cn.hutool.core.util.ObjectUtil;
import com.xuan.validation.TextLength;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;

/**
 * 后台文章查询条件。作者筛选只能缩小当前用户有权查询的范围。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AdminArticleQueryDTO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    // 页码
    @Builder.Default
    @Min(1)
    @Max(100000)
    private Integer page = 1;

    // 每页条数
    @Builder.Default
    @Min(1)
    @Max(100)
    private Integer pageSize = 10;

    // 搜索关键词
    @TextLength(min = 1, max = 100)
    private String keyword;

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
     * 设置页码，传入 null 时使用 1。
     *
     * @param page 请求传入的页码
     */
    public void setPage(Integer page) {
        this.page = ObjectUtil.defaultIfNull(page, 1);
    }

    /**
     * 设置每页条数，传入 null 时使用 10。
     *
     * @param pageSize 请求传入的每页条数
     */
    public void setPageSize(Integer pageSize) {
        this.pageSize = ObjectUtil.defaultIfNull(pageSize, 10);
    }

    /**
     * 设置搜索关键词，去掉首尾空白。
     *
     * @param keyword 请求传入的搜索关键词
     */
    public void setKeyword(String keyword) {
        this.keyword = keyword == null ? null : keyword.strip();
    }

    /**
     * 设置回收站标记，传入 null 时使用 0。
     *
     * @param trash 请求传入的回收站标记
     */
    public void setTrash(Integer trash) {
        this.trash = ObjectUtil.defaultIfNull(trash, 0);
    }
}
