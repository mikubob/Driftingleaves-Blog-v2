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

/** 后台标签。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TagAdminVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /** 标签ID */
    private Long tagId;

    /** 标签名称 */
    private String tagName;

    /** 标签URL别名，唯一且区分大小写 */
    private String slug;

    /** 创建时间 */
    private LocalDateTime createTime;

    /** 更新时间 */
    private LocalDateTime updateTime;

    /** 仅复制响应模型声明的字段。 */
    public static TagAdminVO from(BlogTag row) {
        if (row == null) {
            return null;
        }
        TagAdminVO result = new TagAdminVO();
        BeanUtils.copyProperties(row, result);
        return result;
    }
}
