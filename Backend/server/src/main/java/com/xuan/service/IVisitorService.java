package com.xuan.service;

import com.xuan.dto.VisitorQueryDTO;
import com.xuan.result.PageResult;
import com.xuan.vo.VisitorVO;

import java.util.List;

/**
 * 访客服务接口 - 定义访客档案查询、批量清理及 IP 封禁管控相关的业务操作方法
 * 涵盖后台全量访客浏览统计查询、关联清理删除以及限时或永久 IP 封禁与解封管理
 */
public interface IVisitorService {

    /**
     * 分页查询后台访客档案及浏览统计列表
     * 要求当前账号具备 ALL 数据范围，聚合计算各访客当前保留记录对应的浏览次数
     *
     * @param query 访客分页与多维筛选条件
     * @return 访客统计视图分页结果
     */
    PageResult<VisitorVO> listVisitors(VisitorQueryDTO query);

    /**
     * 根据访客 ID 查询后台访客详情
     * 校验 ALL 查询范围并在只读事务中读取访客档案与访问统计，不存在时返回 404
     *
     * @param id 目标访客 ID
     * @return 访客详情视图
     */
    VisitorVO detail(long id);

    /**
     * 批量删除访客档案记录
     * 单条与批量操作统一走此入口，同步解绑历史浏览记录中的访客引用并在同一事务中原子提交
     *
     * @param items 待删除的访客 ID 字符串列表
     */
    void deleteBatch(List<String> items);

    /**
     * 批量封禁指定访客对应的客户端 IP
     * 单条与批量操作统一走此入口，支持设置封禁截止时间或永久封禁，任一失败则整批回滚
     *
     * @param items 待封禁的访客 ID 字符串列表
     * @param until 封禁截止时间字符串，为空时表示永久封禁
     */
    void blockBatch(List<String> items, String until);

    /**
     * 批量解除指定访客的 IP 访问封禁限制
     * 单条与批量操作统一走此入口，恢复目标访客正常访问状态，任一失败则整批回滚
     *
     * @param items 待解封的访客 ID 字符串列表
     */
    void unblockBatch(List<String> items);
}
