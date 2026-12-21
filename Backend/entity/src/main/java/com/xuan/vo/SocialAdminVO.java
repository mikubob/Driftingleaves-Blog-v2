package com.xuan.vo;

import com.xuan.entity.HomeSocialLink;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.beans.BeanUtils;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;

/** 后台社交链接。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SocialAdminVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /** 社交链接ID */
    private Long socialId;

    /** 名称 */
    private String name;

    /** 图标 */
    private String icon;

    /** 链接地址 */
    private String url;

    /** 排序权重 */
    private Integer sortOrder;

    /** 状态 */
    private Integer status;

    /** 创建时间 */
    private LocalDateTime createTime;

    /** 更新时间 */
    private LocalDateTime updateTime;

    /** 仅复制响应模型声明的字段。 */
    public static SocialAdminVO from(HomeSocialLink row) {
        if (row == null) {
            return null;
        }
        SocialAdminVO result = new SocialAdminVO();
        BeanUtils.copyProperties(row, result);
        return result;
    }
}
