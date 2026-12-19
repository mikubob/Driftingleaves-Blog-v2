package com.xuan.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 主页社交链接及其展示顺序，停用后保留配置。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@TableName("home_social_link")
public class HomeSocialLink implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    // 社交链接ID
    @TableId(type = IdType.AUTO)
    private Long socialId;

    // 名称
    private String name;

    // 图标
    private String icon;

    // 链接地址
    private String url;

    // 排序权重
    private Integer sortOrder;

    // 状态
    private Integer status;

    // 创建时间
    private LocalDateTime createTime;

    // 更新时间
    private LocalDateTime updateTime;

}
