package com.xuan.dto;

import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.ToString;
import lombok.experimental.SuperBuilder;

import java.io.Serial;

/**
 * 关键词分页查询请求参数对象 - 封装按关键词检索的通用分页查询条件
 * 继承通用分页查询参数，包含自动去除首尾空白且最长 100 字符的搜索关键词字段，作为各类关键词分页查询参数的基类
 */
@Data
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode(callSuper = true)
@ToString(callSuper = true)
public class KeywordPageQueryDTO extends PageQueryDTO {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 搜索关键词（去首尾空白后长度 1-100 位）
     */
    @Size(min = 1, max = 100)
    private String keyword;

    /**
     * 设置搜索关键词，去掉首尾空白。
     *
     * @param keyword 请求传入的搜索关键词
     */
    public void setKeyword(String keyword) {
        this.keyword = keyword == null ? null : keyword.strip();
    }
}
