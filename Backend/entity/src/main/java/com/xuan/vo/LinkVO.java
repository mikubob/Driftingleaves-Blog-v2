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

/** 友链申请和写入结果。 */
@Data
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
public class LinkVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /** 友链ID */
    private Long linkId;

    /** 友情链接显示名称 */
    private String linkName;

    /** 友情链接目标URL */
    private String url;

    /** 友链站点头像或图标URL */
    private String avatar;

    /** 友链站点简介 */
    private String description;

    /** 排序值，数值越小越靠前 */
    private Integer sortOrder;

    /** 0待审核 1展示 2驳回/下架 */
    private Integer status;

    /** 创建时间 */
    private LocalDateTime createTime;

    /** 更新时间 */
    private LocalDateTime updateTime;

    /** 仅复制响应模型声明的字段。 */
    public static LinkVO from(BlogFriendLink row) {
        if (row == null) {
            return null;
        }
        LinkVO result = new LinkVO();
        BeanUtils.copyProperties(row, result);
        return result;
    }
}
