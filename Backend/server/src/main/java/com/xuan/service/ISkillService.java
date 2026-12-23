package com.xuan.service;

import com.xuan.dto.KeywordStatusQueryDTO;
import com.xuan.dto.PageQueryDTO;
import com.xuan.dto.SkillCreateDTO;
import com.xuan.dto.SkillWriteDTO;
import com.xuan.entity.CvSkill;
import com.xuan.result.PageResult;
import com.xuan.vo.ManualOrderVO;
import com.xuan.vo.SkillPublicVO;

import java.util.List;

/**
 * 技能服务接口 - 定义个人简历技能展示、排序及后台管理相关的业务操作方法
 * 涵盖公开技能分页展示、手动排序维护、后台全量增删改及批量状态控制，公开与后台共用同一份技能资料
 */
public interface ISkillService {

    /**
     * 查询技能项的完整手动排序列表
     * 按当前生效顺序返回全部技能排序项，供后台拖拽调整展示次序
     *
     * @return 全部技能的手动排序视图列表
     */
    List<ManualOrderVO> manualOrder();

    /**
     * 保存全部技能项的手动排序顺序
     * 校验传入 ID 列表完整无缺漏且具备 ALL 权限后，在同一事务中批量更新排序值
     *
     * @param orderedIds 按新顺序排列的完整技能 ID 列表
     */
    void saveManualOrder(List<String> orderedIds);

    /**
     * 分页查询公开展示的技能列表
     * 仅返回处于展示状态的技能记录及允许对外公开的脱敏字段
     *
     * @param query 分页查询条件
     * @return 公开技能分页结果
     */
    PageResult<SkillPublicVO> publicItems(PageQueryDTO query);

    /**
     * 分页查询后台技能列表
     * 要求当前账号具备 ALL 查询数据范围，支持按关键词和展示状态筛选全部技能
     *
     * @param query 关键词、状态及分页查询条件
     * @return 后台技能实体分页结果
     */
    PageResult<CvSkill> listItems(KeywordStatusQueryDTO query);

    /**
     * 根据技能 ID 查询后台技能详情
     * 校验 ALL 查询范围并在只读事务中读取完整技能资料，不存在时返回 404
     *
     * @param id 目标技能 ID
     * @return 技能实体详情
     */
    CvSkill detail(long id);

    /**
     * 新增一条个人技能记录
     * 校验 ALL 权限后落库技能资料，并与操作成功日志在同一事务中共同提交
     *
     * @param request 技能创建写入参数
     * @return 创建成功后的技能实体
     */
    CvSkill create(SkillCreateDTO request);

    /**
     * 根据技能 ID 更新技能资料
     * 复核原会话与 ALL 数据范围后完整替换允许修改的技能字段，并记录操作日志
     *
     * @param id 目标技能 ID
     * @param request 技能更新写入参数
     * @return 更新后的技能实体
     */
    CvSkill update(long id, SkillWriteDTO request);

    /**
     * 批量删除个人技能记录
     * 单条与批量操作统一走此入口，所有删除操作在同一事务中原子提交
     *
     * @param items 待删除的技能 ID 字符串列表
     */
    void deleteBatch(List<String> items);

    /**
     * 批量修改个人技能的展示状态
     * 单条与批量操作统一走此入口，全部目标校验通过后统一写入，失败则整批回滚
     *
     * @param items 待变更状态的技能 ID 字符串列表
     * @param status 目标展示状态值
     */
    void changeStatusBatch(List<String> items, int status);
}
