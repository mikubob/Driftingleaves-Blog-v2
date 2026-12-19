package com.xuan.service;

import com.baomidou.mybatisplus.spring.service.IService;
import com.xuan.dto.ExperienceCreateDTO;
import com.xuan.dto.ExperienceQueryDTO;
import com.xuan.dto.ExperienceWriteDTO;
import com.xuan.entity.CvExperience;
import com.xuan.model.ManualOrderRow;
import com.xuan.result.PageResult;
import com.xuan.vo.ExperiencePublicVO;

import java.util.List;

/**
 * 经历业务接口，公开展示和后台管理使用同一份资料。
 */
public interface IExperienceService extends IService<CvExperience> {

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
     * 查询公开经历列表，只返回展示中的记录和允许公开的字段。
     *
     * @param query 分页及筛选条件
     */
    PageResult<ExperiencePublicVO> publicItems(ExperienceQueryDTO query);

    /**
     * 分页查询后台经历，查询权限必须有 ALL 范围。
     *
     * @param query 分页及筛选条件
     */
    PageResult<CvExperience> listItems(ExperienceQueryDTO query);

    /**
     * 根据 ID 查询经历详情，资料在同一个只读事务中读取。
     *
     * @param id 经历 ID
     */
    CvExperience detail(long id);

    /**
     * 新增经历，先锁住操作者，资料和成功日志一起提交。
     *
     * @param request 经历写入参数
     */
    CvExperience create(ExperienceCreateDTO request);

    /**
     * 根据 ID 更新经历，加锁后重新检查原会话、ALL 范围，再完整替换资料。
     *
     * @param id 经历 ID
     * @param request 经历写入参数
     */
    CvExperience update(long id, ExperienceWriteDTO request);

    /**
     * 批量删除经历，单条也走此入口，所有数据库修改一起提交。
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
