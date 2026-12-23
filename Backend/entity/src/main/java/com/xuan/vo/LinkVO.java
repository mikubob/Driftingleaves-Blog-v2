package com.xuan.vo;

import com.xuan.entity.BlogFriendLink;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.SuperBuilder;
import org.springframework.beans.BeanUtils;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 友链基础视图对象 - 用于封装返回给前端的友链申请与写入结果数据
 * 包含友链基础展示信息、排序权重、审核状态及创建更新时间，适用于友链申请提交及后台友链写入响应场景。
 */
@Data
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
public class LinkVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 友链 ID
     */
    private Long linkId;

    /**
     * 友情链接显示名称
     */
    private String linkName;

    /**
     * 友情链接目标 URL
     */
    private String url;

    /**
     * 友链站点头像或图标 URL
     */
    private String avatar;

    /**
     * 友链站点简介
     */
    private String description;

    /**
     * 排序值，数值越小越靠前
     */
    private Integer sortOrder;

    /**
     * 审核展示状态（0-待审核，1-展示，2-驳回/下架）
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
     * 将友链实体转换为友链基础视图对象，仅复制响应模型声明的字段。
     *
     * @param row 友链实体对象
     * @return 友链基础视图对象，入参为空时返回 null
     */
    public static LinkVO from(BlogFriendLink row) {
        if (row == null) {
            return null;
        }
        LinkVO result = new LinkVO();
        BeanUtils.copyProperties(row, result);
        return result;
    }
}
