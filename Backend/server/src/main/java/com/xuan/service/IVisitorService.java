package com.xuan.service;

import com.baomidou.mybatisplus.spring.service.IService;
import com.xuan.dto.VisitorQueryDTO;
import com.xuan.entity.BlogVisitor;
import com.xuan.result.PageResult;
import com.xuan.vo.VisitorVO;

import java.util.List;

/**
 * 查询访客统计和管理访客 IP 封禁。
 */
public interface IVisitorService extends IService<BlogVisitor> {

    /**
     * 分页查询访客资料及当前保留的浏览次数，需要 ALL 范围。
     *
     * @param query 分页与筛选条件
     */
    PageResult<VisitorVO> listVisitors(VisitorQueryDTO query);

    /**
     * 根据 ID 查询访客详情。
     *
     * @param id 访客 ID
     */
    VisitorVO detail(long id);

    /**
     * 批量删除访客，单条也走此入口，所有数据库修改一起提交。
     *
     * @param items 选中的记录 ID
     */
    void deleteBatch(List<String> items);

    /**
     * 批量封禁访客 IP，单条也走此入口，任一失败则整批回滚。
     *
     * @param items 选中的记录 ID
     * @param until 封禁截止时间，留空表示永久封禁
     */
    void blockBatch(List<String> items, String until);

    /**
     * 批量解除访客限制，单条也走此入口，任一失败则整批回滚。
     *
     * @param items 选中的记录 ID
     */
    void unblockBatch(List<String> items);
}
