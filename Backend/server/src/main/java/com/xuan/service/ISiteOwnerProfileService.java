package com.xuan.service;

import com.baomidou.mybatisplus.spring.service.IService;
import com.xuan.dto.SiteOwnerProfileWriteDTO;
import com.xuan.entity.SiteOwnerProfile;
import com.xuan.vo.SiteOwnerProfilePublicVO;

/**
 * 站长资料业务接口，主页、博客和简历共用。
 */
public interface ISiteOwnerProfileService extends IService<SiteOwnerProfile> {

    /**
     * 查询站长公开资料，未设置时返回 null。
     *
     * @return 公开资料，未设置时返回 null
     */
    SiteOwnerProfilePublicVO publicProfile();

    /**
     * 查询站长资料。
     *
     * @return 站长资料详情
     */
    SiteOwnerProfile detail();

    /**
     * 设置或更新站长资料，锁定资料后完整保存。
     *
     * @param request 站长资料写入参数
     * @return 保存后的站长资料
     */
    SiteOwnerProfile replace(SiteOwnerProfileWriteDTO request);
}
