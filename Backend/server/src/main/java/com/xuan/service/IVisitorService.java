package com.xuan.service;

import com.baomidou.mybatisplus.spring.service.IService;
import com.xuan.dto.BatchItemDTO;
import com.xuan.dto.VisitorQueryDTO;
import com.xuan.entity.BlogVisitor;
import com.xuan.model.ResourceVersion;
import com.xuan.result.PageResult;
import com.xuan.vo.BatchVersionsVO;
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
     * @return 访客资料与浏览次数分页结果
     */
    PageResult<VisitorVO> listVisitors(VisitorQueryDTO query);

    /**
     * 根据 ID 查询访客详情，版本包含封禁状态及目标地址。
     *
     * @param id 访客 ID
     * @return 访客详情及其版本
     */
    ResourceVersion<VisitorVO> detail(long id);

    /**
     * 批量删除访客，单条也走此入口，所有数据库修改一起提交。
     *
     * @param items 目标访客 ID 和对应版本
     */
    void deleteBatch(List<BatchItemDTO> items);

    /**
     * 批量封禁访客 IP，单条也走此入口，任一失败则整批回滚。
     *
     * @param items 目标访客 ID 和对应版本
     * @param until 封禁截止时间，留空表示永久封禁
     * @return 按请求顺序排列的封禁后版本
     */
    BatchVersionsVO blockBatch(List<BatchItemDTO> items, String until);

    /**
     * 批量解除访客限制，单条也走此入口，任一失败则整批回滚。
     *
     * @param items 目标访客 ID 和对应版本
     * @return 按请求顺序排列的解封后版本
     */
    BatchVersionsVO unblockBatch(List<BatchItemDTO> items);
}
