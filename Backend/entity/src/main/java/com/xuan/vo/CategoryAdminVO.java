package com.xuan.vo;

import com.xuan.entity.BlogCategory;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.beans.BeanUtils;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;

/** 后台分类。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CategoryAdminVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /** 分类ID */
    private Long categoryId;

    /** 分类名称 */
    private String categoryName;

    /** 分类URL别名，唯一且区分大小写 */
    private String slug;

    /** 分类说明 */
    private String description;

    /** 排序值，数值越小越靠前 */
    private Integer sortOrder;

    /** 0隐藏 1展示；不改变文章发布状态 */
    private Integer status;

    /** 创建时间 */
    private LocalDateTime createTime;

    /** 更新时间 */
    private LocalDateTime updateTime;

    /** 仅复制响应模型声明的字段。 */
    public static CategoryAdminVO from(BlogCategory row) {
        if (row == null) {
            return null;
        }
        CategoryAdminVO result = new CategoryAdminVO();
        BeanUtils.copyProperties(row, result);
        return result;
    }
}
