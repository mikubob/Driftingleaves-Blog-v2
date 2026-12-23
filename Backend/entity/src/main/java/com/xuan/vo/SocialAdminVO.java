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

/**
 * 后台社交链接视图对象 - 用于封装返回给前端的管理端主页社交外链数据
 * 包含社交链接名称、图标、跳转地址、排序权重、状态及审计时间，适用于后台主页社交链接管理场景
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SocialAdminVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 社交链接ID
     */
    private Long socialId;

    /**
     * 社交平台名称
     */
    private String name;

    /**
     * 图标标识或地址
     */
    private String icon;

    /**
     * 社交主页链接地址
     */
    private String url;

    /**
     * 排序权重
     */
    private Integer sortOrder;

    /**
     * 启用状态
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
     * 从社交链接实体转换为后台视图对象（仅复制响应模型声明的字段）
     *
     * @param row 社交链接实体对象
     * @return 后台社交链接视图对象，入参为空时返回 null
     */
    public static SocialAdminVO from(HomeSocialLink row) {
        if (row == null) {
            return null;
        }
        SocialAdminVO result = new SocialAdminVO();
        BeanUtils.copyProperties(row, result);
        return result;
    }
}
