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
 * 公开文章查询请求参数对象 - 封装前台文章列表的多条件分页筛选条件
 * 继承关键词分页查询参数，包含分类、标签、作者及归档月份条件；ID 参数先以字符串接收，经入口校验后再交由业务层解析，适用于公开文章分页查询接口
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
     * 归档月份（格式 yyyy-MM）
     */
    @Pattern(regexp = "[1-9][0-9]{3}-(0[1-9]|1[0-2])", message = "{validation.month}")
    private String month;
}
