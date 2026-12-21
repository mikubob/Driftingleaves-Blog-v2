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
 * 按关键词分页查询，去掉首尾空白后最多 100 个字符。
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

    // 搜索关键词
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
