package com.xuan.service;

import com.baomidou.mybatisplus.spring.service.IService;
import com.xuan.dto.BatchItemDTO;
import com.xuan.dto.DisplayQueryDTO;
import com.xuan.dto.SkillCreateDTO;
import com.xuan.dto.SkillWriteDTO;
import com.xuan.entity.CvSkill;
import com.xuan.model.ManualOrderRow;
import com.xuan.model.ResourceVersion;
import com.xuan.result.PageResult;
import com.xuan.vo.BatchVersionsVO;
import com.xuan.vo.SkillPublicVO;

import java.util.List;

/**
 * 技能业务接口，公开展示和后台管理使用同一份资料。
 */
public interface ISkillService extends IService<CvSkill> {

    /**
     * 查询同一范围内的完整顺序和版本。
     *
     * @return 完整顺序和排序版本
     */
    ResourceVersion<List<ManualOrderRow>> manualOrder();

    /**
     * 保存手动排序。
     *
     * @param orderedIds 按新顺序排列的完整 ID 列表
     * @param revision 客户端提交的排序版本
     */
    void saveManualOrder(List<String> orderedIds, String revision);

    /**
     * 查询公开技能列表，只返回展示中的记录和允许公开的字段。
     *
     * @param query 分页及筛选条件
     * @return 公开技能分页结果
     */
    PageResult<SkillPublicVO> publicItems(DisplayQueryDTO query);

    /**
     * 分页查询后台技能，查询权限必须有 ALL 范围。
     *
     * @param query 分页及筛选条件
     * @return 后台技能分页结果
     */
    PageResult<CvSkill> listItems(DisplayQueryDTO query);

    /**
     * 根据 ID 查询技能详情及版本，资料和版本在同一个只读事务中读取。
     *
     * @param id 技能 ID
     * @return 技能详情及当前版本
     */
    ResourceVersion<CvSkill> detail(long id);

    /**
     * 新增技能，先锁住操作者，资料和成功日志一起提交。
     *
     * @param request 技能写入参数
     * @return 创建后的技能及版本
     */
    ResourceVersion<CvSkill> create(SkillCreateDTO request);

    /**
     * 根据 ID 更新技能，加锁后重新检查原会话、ALL 范围和版本，再完整替换资料。
     *
     * @param id 技能 ID
     * @param request 技能写入参数
     * @param revision 客户端提交的版本
     * @return 更新后的技能及版本
     */
    ResourceVersion<CvSkill> update(long id, SkillWriteDTO request, String revision);

    /**
     * 批量删除技能，单条也走此入口，所有数据库修改一起提交。
     *
     * @param items 按请求顺序提交的目标 ID 和版本
     */
    void deleteBatch(List<BatchItemDTO> items);

    /**
     * 批量修改状态，单条也走此入口，全部版本通过后写入。
     *
     * @param items 按请求顺序提交的目标 ID 和版本
     * @param status 目标状态
     * @return 按请求顺序返回的最新版本
     */
    BatchVersionsVO changeStatusBatch(List<BatchItemDTO> items, int status);
}
