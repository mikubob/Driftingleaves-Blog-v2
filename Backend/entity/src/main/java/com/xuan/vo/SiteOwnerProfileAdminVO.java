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

/** 后台站长资料。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SiteOwnerProfileAdminVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /** 站长资料ID */
    private Long profileId;

    /** 昵称 */
    private String nickname;

    /** 个人标语 */
    private String tagline;

    /** 描述 */
    private String description;

    /** 头像URL */
    private String avatar;

    /** 个人网站地址 */
    private String website;

    /** 公开联系邮箱 */
    private String publicEmail;

    /** GitHub地址 */
    private String githubUrl;

    /** 属地信息 */
    private String location;

    /** 创建时间 */
    private LocalDateTime createTime;

    /** 更新时间 */
    private LocalDateTime updateTime;

    /** 仅复制响应模型声明的字段。 */
    public static SiteOwnerProfileAdminVO from(SiteOwnerProfile row) {
        if (row == null) {
            return null;
        }
        SiteOwnerProfileAdminVO result = new SiteOwnerProfileAdminVO();
        BeanUtils.copyProperties(row, result);
        return result;
    }
}
