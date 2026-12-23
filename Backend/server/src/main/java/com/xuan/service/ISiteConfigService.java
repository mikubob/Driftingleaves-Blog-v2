package com.xuan.service;

import com.xuan.dto.ConfigWriteDTO;
import com.xuan.vo.ConfigVO;

import java.util.List;

/**
 * 站点配置服务接口 - 定义白名单站点开关与全局配置查询更新相关的业务操作方法
 * 涵盖公开站点配置读取、后台白名单配置列表及变更持久化，更新提交后评论与留言模块立即生效
 */
public interface ISiteConfigService {

    /**
     * 查询允许对外公开的站点配置列表
     * 仅返回白名单内且标记为公开（isPublic=1）的站点配置项，过滤内部受限配置
     *
     * @return 允许公开展示的站点配置视图列表
     */
    List<ConfigVO> publicConfigs();

    /**
     * 查询后台可管理的全部白名单站点配置
     * 仅返回系统预定义白名单内的固定配置键列表，屏蔽未纳入管理的未知配置项
     *
     * @return 白名单范围内的后台站点配置视图列表
     */
    List<ConfigVO> listConfigs();

    /**
     * 根据配置键查询单条站点配置详情
     * 在只读事务中按白名单配置键检索，遇到未知键或记录不存在时统一返回 404
     *
     * @param key 目标站点配置键名
     * @return 站点配置详情视图
     */
    ConfigVO detail(String key);

    /**
     * 根据配置键更新站点配置值
     * 校验操作者身份、管理权限与白名单合法性，配置变更与操作成功日志在同一事务内共同提交
     *
     * @param key 目标站点配置键名
     * @param request 站点配置值写入参数
     * @return 更新生效后的站点配置视图
     */
    ConfigVO update(String key, ConfigWriteDTO request);
}
