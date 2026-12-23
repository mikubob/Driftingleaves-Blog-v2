package com.xuan.service;

import com.xuan.dto.ExperienceCreateDTO;
import com.xuan.dto.ExperiencePublicQueryDTO;
import com.xuan.dto.ExperienceQueryDTO;
import com.xuan.dto.ExperienceWriteDTO;
import com.xuan.entity.CvExperience;
import com.xuan.result.PageResult;
import com.xuan.vo.ExperiencePublicVO;
import com.xuan.vo.ManualOrderVO;

import java.util.List;

/**
 * 经历服务接口 - 定义个人简历经历展示、排序及后台管理相关的业务操作方法
 * 涵盖公开经历列表、手动排序维护、全量后台增删改及批量状态控制，公开与后台共用同一份经历数据
 */
public interface IExperienceService {

    /**
     * 查询经历的完整手动排序列表
     * 按当前生效顺序返回全部经历排序项，供后台拖拽调整展示顺序
     *
     * @return 全部经历的手动排序视图列表
     */
    List<ManualOrderVO> manualOrder();

    /**
     * 保存全部经历的手动排序顺序
     * 校验传入 ID 列表完整无缺漏且具备 ALL 权限后，在同一事务中更新排序值
     *
     * @param orderedIds 按新顺序排列的完整经历 ID 列表
     */
    void saveManualOrder(List<String> orderedIds);

    /**
     * 分页查询公开展示的经历列表
     * 仅返回处于展示状态的经历记录及允许对外公开的脱敏字段
     *
     * @param query 公开经历分页及筛选条件
     * @return 公开经历分页结果
     */
    PageResult<ExperiencePublicVO> publicItems(ExperiencePublicQueryDTO query);

    /**
     * 分页查询后台经历列表
     * 要求当前账号具备 ALL 查询数据范围，支持按条件检索全部状态的经历记录
     *
     * @param query 后台经历分页及筛选条件
     * @return 后台经历实体分页结果
     */
    PageResult<CvExperience> listItems(ExperienceQueryDTO query);

    /**
     * 根据经历 ID 查询后台经历详情
     * 校验 ALL 查询范围并在只读事务中读取完整经历资料，不存在时返回 404
     *
     * @param id 目标经历 ID
     * @return 经历实体详情
     */
    CvExperience detail(long id);

    /**
     * 新增一条简历经历记录
     * 校验 ALL 权限后写入经历资料，并与操作成功日志在同一事务中共同提交
     *
     * @param request 经历创建写入参数
     * @return 创建成功后的经历实体
     */
    CvExperience create(ExperienceCreateDTO request);

    /**
     * 根据经历 ID 更新经历资料
     * 校验原会话及 ALL 数据范围后完整替换允许修改的字段，并记录操作日志
     *
     * @param id 目标经历 ID
     * @param request 经历更新写入参数
     * @return 更新后的经历实体
     */
    CvExperience update(long id, ExperienceWriteDTO request);

    /**
     * 批量删除简历经历记录
     * 单条与批量操作统一走此入口，所有删除操作在同一事务中原子提交
     *
     * @param items 待删除的经历 ID 字符串列表
     */
    void deleteBatch(List<String> items);

    /**
     * 批量修改简历经历的展示状态
     * 单条与批量操作统一走此入口，全部目标校验通过后统一写入，失败则整批回滚
     *
     * @param items 待变更状态的经历 ID 字符串列表
     * @param status 目标展示状态值
     */
    void changeStatusBatch(List<String> items, int status);
}
