package com.xuan.service;

import com.xuan.dto.KeywordStatusQueryDTO;
import com.xuan.dto.SocialCreateDTO;
import com.xuan.dto.SocialWriteDTO;
import com.xuan.entity.HomeSocialLink;
import com.xuan.result.PageResult;
import com.xuan.vo.ManualOrderVO;
import com.xuan.vo.SocialPublicVO;

import java.util.List;

/**
 * 社交链接服务接口 - 定义主页社交账号展示、排序及后台管理相关的业务操作方法
 * 涵盖公开社交列表、手动排序维护、后台增删改及批量状态控制，公开展示与后台管理共用同一份资料
 */
public interface ISocialService {

    /**
     * 查询社交链接的完整手动排序列表
     * 按当前生效顺序返回全部社交链接排序项，供后台拖拽调整展示顺序
     *
     * @return 全部社交链接的手动排序视图列表
     */
    List<ManualOrderVO> manualOrder();

    /**
     * 保存全部社交链接的手动排序顺序
     * 校验传入 ID 列表完整无缺漏且具备 ALL 权限后，在同一事务中批量更新排序值
     *
     * @param orderedIds 按新顺序排列的完整社交链接 ID 列表
     */
    void saveManualOrder(List<String> orderedIds);

    /**
     * 查询前台公开展示的社交链接列表
     * 仅返回处于展示状态的社交链接记录及允许对外公开的脱敏字段
     *
     * @return 公开社交链接视图列表
     */
    List<SocialPublicVO> publicItems();

    /**
     * 分页查询后台社交链接列表
     * 要求当前账号具备 ALL 查询数据范围，支持按关键词和展示状态筛选全部记录
     *
     * @param query 关键词、状态及分页查询条件
     * @return 后台社交链接实体分页结果
     */
    PageResult<HomeSocialLink> listItems(KeywordStatusQueryDTO query);

    /**
     * 根据社交链接 ID 查询后台详情
     * 校验 ALL 查询范围并在只读事务中读取完整社交链接资料，不存在时返回 404
     *
     * @param id 目标社交链接 ID
     * @return 社交链接实体详情
     */
    HomeSocialLink detail(long id);

    /**
     * 新增一条社交链接记录
     * 校验 ALL 权限后落库社交链接资料，并与操作成功日志在同一事务中共同提交
     *
     * @param request 社交链接创建写入参数
     * @return 创建成功后的社交链接实体
     */
    HomeSocialLink create(SocialCreateDTO request);

    /**
     * 根据社交链接 ID 更新社交链接资料
     * 复核原会话与 ALL 数据范围后完整替换允许修改的字段，并记录操作日志
     *
     * @param id 目标社交链接 ID
     * @param request 社交链接更新写入参数
     * @return 更新后的社交链接实体
     */
    HomeSocialLink update(long id, SocialWriteDTO request);

    /**
     * 批量删除社交链接记录
     * 单条与批量操作统一走此入口，所有删除操作在同一事务中原子提交
     *
     * @param items 待删除的社交链接 ID 字符串列表
     */
    void deleteBatch(List<String> items);

    /**
     * 批量修改社交链接的展示状态
     * 单条与批量操作统一走此入口，全部目标校验通过后统一写入，失败则整批回滚
     *
     * @param items 待变更状态的社交链接 ID 字符串列表
     * @param status 目标展示状态值
     */
    void changeStatusBatch(List<String> items, int status);
}
