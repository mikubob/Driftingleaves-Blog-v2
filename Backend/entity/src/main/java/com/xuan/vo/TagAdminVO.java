package com.xuan.vo;

import com.xuan.entity.BlogTag;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.beans.BeanUtils;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 后台文章标签视图对象 - 用于封装返回给前端的管理端标签数据
 * 包含标签 ID、名称、唯一 URL 别名及创建更新时间，适用于后台标签列表与编辑管理场景
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TagAdminVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 标签ID
     */
    private Long tagId;

    /**
     * 标签名称
     */
    private String tagName;

    /**
     * 标签URL别名，唯一且区分大小写
     */
    private String slug;

    /**
     * 创建时间
     */
    private LocalDateTime createTime;

    /**
     * 更新时间
     */
    private LocalDateTime updateTime;

    /**
     * 从标签实体转换为后台视图对象（仅复制响应模型声明的字段）
     *
     * @param row 标签实体对象
     * @return 后台标签视图对象，入参为空时返回 null
     */
    public static TagAdminVO from(BlogTag row) {
        if (row == null) {
            return null;
        }
        TagAdminVO result = new TagAdminVO();
        BeanUtils.copyProperties(row, result);
        return result;
    }
}
