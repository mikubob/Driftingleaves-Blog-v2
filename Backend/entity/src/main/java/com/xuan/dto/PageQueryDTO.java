package com.xuan.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.SuperBuilder;

import java.io.Serial;
import java.io.Serializable;

/**
 * 分页查询基础请求参数对象 - 用于承载通用分页查询条件
 * 包含当前页码与每页条数配置，默认第 1 页、每页 10 条，单页最多查询 100 条记录
 */
@Data
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
public class PageQueryDTO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 当前页码，从 1 开始，最大 100000，默认值为 1
     */
    @Builder.Default
    @Min(1)
    @Max(100000)
    private Integer page = 1;

    /**
     * 每页返回条数，取值范围 1-100，默认值为 10
     */
    @Builder.Default
    @Min(1)
    @Max(100)
    private Integer pageSize = 10;

    /**
     * 设置页码，传入 null 时使用 1。
     *
     * @param page 请求传入的页码
     */
    public void setPage(Integer page) {
        this.page = page == null ? 1 : page;
    }

    /**
     * 设置每页条数，传入 null 时使用 10。
     *
     * @param pageSize 请求传入的每页条数
     */
    public void setPageSize(Integer pageSize) {
        this.pageSize = pageSize == null ? 10 : pageSize;
    }
}
