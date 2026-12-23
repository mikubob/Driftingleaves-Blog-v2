package com.xuan.service;

import com.xuan.dto.SiteOwnerProfileWriteDTO;
import com.xuan.entity.SiteOwnerProfile;
import com.xuan.vo.SiteOwnerProfilePublicVO;

/**
 * 站长资料服务接口 - 定义站长公开档案查询及后台全局资料维护相关的业务操作方法
 * 涵盖单份全站共用站长资料的公开脱敏展示与整体覆写更新，为主页、博客与简历端提供统一数据来源
 */
public interface ISiteOwnerProfileService {

    /**
     * 查询对外公开展示的站长资料
     * 仅返回允许公开的脱敏字段，若后台尚未初始化站长资料则返回 null
     *
     * @return 站长公开资料视图，尚未配置时返回 null
     */
    SiteOwnerProfilePublicVO publicProfile();

    /**
     * 查询后台完整的站长资料详情
     * 校验后台查询权限后在只读事务中读取当前保存的站长资料实体
     *
     * @return 站长资料完整实体详情
     */
    SiteOwnerProfile detail();

    /**
     * 初始化或完整替换站长资料
     * 校验操作权限后以全量字段覆盖保存站长资料，并与操作日志在同一事务中提交
     *
     * @param request 站长资料全量写入参数
     * @return 保存生效后的站长资料实体
     */
    SiteOwnerProfile replace(SiteOwnerProfileWriteDTO request);
}
