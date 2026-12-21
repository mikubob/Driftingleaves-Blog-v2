package com.xuan.dto;

import jakarta.validation.constraints.Pattern;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.ToString;
import lombok.experimental.SuperBuilder;

import java.io.Serial;

/**
 * 公开文章只收这些筛选条件，ID 先保留字符串，入口检查通过后再交给业务层。
 */
@Data
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode(callSuper = true)
@ToString(callSuper = true)
public class ArticleQueryDTO extends KeywordPageQueryDTO {

    @Serial
    private static final long serialVersionUID = 1L;

    // 分类ID
    private String categoryId;

    // 标签ID
    private String tagId;

    // 作者ID
    private String authorId;

    // 归档月份
    @Pattern(regexp = "[1-9][0-9]{3}-(0[1-9]|1[0-2])", message = "{validation.month}")
    private String month;
}
