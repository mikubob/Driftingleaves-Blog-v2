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

/**
 * 后台分类视图对象 - 用于封装返回给前端的后台文章分类管理数据
 * 包含分类基础信息、URL 别名、排序权重、展示状态及维护时间，适用于后台分类列表、详情及编辑场景。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CategoryAdminVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 分类 ID
     */
    private Long categoryId;

    /**
     * 分类名称
     */
    private String categoryName;

    /**
     * 分类 URL 别名，唯一且区分大小写
     */
    private String slug;

    /**
     * 分类说明
     */
    private String description;

    /**
     * 排序值，数值越小越靠前
     */
    private Integer sortOrder;

    /**
     * 展示状态（0-隐藏，1-展示；不改变文章发布状态）
     */
    private Integer status;

    /**
     * 创建时间
     */
    private LocalDateTime createTime;

    /**
     * 更新时间
     */
    private LocalDateTime updateTime;

    /**
     * 将分类实体转换为后台分类视图对象，仅复制响应模型声明的字段。
     *
     * @param row 分类实体对象
     * @return 后台分类视图对象，入参为空时返回 null
     */
    public static CategoryAdminVO from(BlogCategory row) {
        if (row == null) {
            return null;
        }
        CategoryAdminVO result = new CategoryAdminVO();
        BeanUtils.copyProperties(row, result);
        return result;
    }
}
