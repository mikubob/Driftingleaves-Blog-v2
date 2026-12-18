package com.xuan.dto;

import cn.hutool.core.util.ObjectUtil;
import com.xuan.validation.TextLength;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;

/**
 * 按编码或名称里的文字查权限，模块和状态要精确匹配。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PermissionQueryDTO implements Serializable {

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

    // 所属模块
    @Pattern(regexp = "[a-z][a-z0-9_]{0,31}", message = "{validation.lowercaseCode32}")
    private String module;

    // 状态
    @Min(0)
    @Max(1)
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

    /**
     * 设置搜索关键词，去掉首尾空白。
     *
     * @param keyword 请求传入的搜索关键词
     */
    public void setKeyword(String keyword) {
        this.keyword = keyword == null ? null : keyword.strip();
    }

    /**
     * 设置所属模块，去掉首尾空白。
     *
     * @param module 请求传入的所属模块
     */
    public void setModule(String module) {
        this.module = module == null ? null : module.strip();
    }
}
