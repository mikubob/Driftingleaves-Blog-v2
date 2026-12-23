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
 * 讨论分页查询抽象基类请求参数对象 - 封装评论与公开留言共用的分页参数
 * 包含页码（默认 1，上限 100000）与每页条数（默认 10，最大 50），作为各类评论和留言分页查询参数的父类
 */
@Data
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
public abstract class DiscussionPageQueryDTO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 页码（范围 1-100000，默认 1）
     */
    @Builder.Default
    @Min(1)
    @Max(100000)
    private Integer page = 1;

    /**
     * 每页条数（范围 1-50，默认 10）
     */
    @Builder.Default
    @Min(1)
    @Max(50)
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
