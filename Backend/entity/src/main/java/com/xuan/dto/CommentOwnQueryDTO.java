package com.xuan.dto;

import cn.hutool.core.util.ObjectUtil;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;

/**
 * 本人查询不能传 userId，下架文章的评论也保留。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CommentOwnQueryDTO implements Serializable {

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
    @Max(50)
    private Integer pageSize = 10;

    // 文章ID
    private String articleId;

    // 状态
    @Min(0)
    @Max(2)
    private Integer status;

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
}
