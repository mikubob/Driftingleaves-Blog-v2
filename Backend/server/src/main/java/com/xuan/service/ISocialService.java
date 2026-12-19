package com.xuan.service;

import com.baomidou.mybatisplus.spring.service.IService;
import com.xuan.dto.DisplayQueryDTO;
import com.xuan.dto.SocialCreateDTO;
import com.xuan.dto.SocialWriteDTO;
import com.xuan.entity.HomeSocialLink;
import com.xuan.model.ManualOrderRow;
import com.xuan.result.PageResult;
import com.xuan.vo.SocialPublicVO;

import java.util.List;

/**
 * 社交链接业务接口，公开展示和后台管理使用同一份资料。
 */
public interface ISocialService extends IService<HomeSocialLink> {

    /**
     * 查询同一范围内的完整顺序。
     *
     */
    List<ManualOrderRow> manualOrder();

    /**
     * 保存手动排序。
     *
     * @param orderedIds 按新顺序排列的完整 ID 列表
     */
    void saveManualOrder(List<String> orderedIds);

    /**
     * 查询公开社交链接列表，只返回展示中的记录和允许公开的字段。
     *
     */
    List<SocialPublicVO> publicItems();

    /**
     * 分页查询后台社交链接，查询权限必须有 ALL 范围。
     *
     * @param query 分页及筛选条件
     */
    PageResult<HomeSocialLink> listItems(DisplayQueryDTO query);

    /**
     * 根据 ID 查询社交链接详情，资料在同一个只读事务中读取。
     *
     * @param id 社交链接 ID
     */
    HomeSocialLink detail(long id);

    /**
     * 新增社交链接，先锁住操作者，资料和成功日志一起提交。
     *
     * @param request 社交链接写入参数
     */
    HomeSocialLink create(SocialCreateDTO request);

    /**
     * 根据 ID 更新社交链接，加锁后重新检查原会话、ALL 范围，再完整替换资料。
     *
     * @param id 社交链接 ID
     * @param request 社交链接写入参数
     */
    HomeSocialLink update(long id, SocialWriteDTO request);

    /**
     * 批量删除社交链接，单条也走此入口，所有数据库修改一起提交。
     *
     * @param items 选中的记录 ID
     */
    void deleteBatch(List<String> items);

    /**
     * 批量修改状态，单条也走此入口，全部目标校验通过后写入。
     *
     * @param items 选中的记录 ID
     * @param status 目标状态
     */
    void changeStatusBatch(List<String> items, int status);
}
