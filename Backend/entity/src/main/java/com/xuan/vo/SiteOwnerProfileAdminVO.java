package com.xuan.vo;

import com.xuan.entity.SiteOwnerProfile;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.beans.BeanUtils;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 后台站长资料视图对象 - 用于封装返回给前端的管理端站长个人信息数据
 * 包含资料 ID、昵称、标语、简介、头像、外链联系方式及创建更新时间，适用于后台站点主人信息维护场景
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SiteOwnerProfileAdminVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 站长资料ID
     */
    private Long profileId;

    /**
     * 站长昵称
     */
    private String nickname;

    /**
     * 个人标语
     */
    private String tagline;

    /**
     * 个人简介描述
     */
    private String description;

    /**
     * 头像URL
     */
    private String avatar;

    /**
     * 个人网站地址
     */
    private String website;

    /**
     * 公开联系邮箱
     */
    private String publicEmail;

    /**
     * GitHub 主页地址
     */
    private String githubUrl;

    /**
     * 属地信息
     */
    private String location;

    /**
     * 创建时间
     */
    private LocalDateTime createTime;

    /**
     * 更新时间
     */
    private LocalDateTime updateTime;

    /**
     * 从站长资料实体转换为后台视图对象（仅复制响应模型声明的字段）
     *
     * @param row 站长资料实体对象
     * @return 后台站长资料视图对象，入参为空时返回 null
     */
    public static SiteOwnerProfileAdminVO from(SiteOwnerProfile row) {
        if (row == null) {
            return null;
        }
        SiteOwnerProfileAdminVO result = new SiteOwnerProfileAdminVO();
        BeanUtils.copyProperties(row, result);
        return result;
    }
}
