package com.xuan.service;

import com.xuan.dto.KeywordStatusQueryDTO;
import com.xuan.dto.MusicCreateDTO;
import com.xuan.dto.MusicWriteDTO;
import com.xuan.dto.PageQueryDTO;
import com.xuan.entity.BlogMusic;
import com.xuan.result.PageResult;
import com.xuan.vo.ManualOrderVO;
import com.xuan.vo.MusicPublicVO;

import java.util.List;

/**
 * 音乐服务接口 - 定义站点背景音乐展示、排序及后台曲目管理相关的业务操作方法
 * 涵盖公开播放列表查询、手动排序维护、曲目增删改与批量状态变更，公开展示与后台管理共用同一份曲目资料
 */
public interface IMusicService {

    /**
     * 查询曲目的完整手动排序列表
     * 按当前生效播放顺序返回全部曲目排序项，供后台拖拽调整顺序
     *
     * @return 全部曲目的手动排序视图列表
     */
    List<ManualOrderVO> manualOrder();

    /**
     * 保存全部曲目的手动排序顺序
     * 校验传入 ID 列表完整无缺漏且具备 ALL 权限后，在同一事务中更新排序值
     *
     * @param orderedIds 按新顺序排列的完整曲目 ID 列表
     */
    void saveManualOrder(List<String> orderedIds);

    /**
     * 分页查询前台公开展示的音乐列表
     * 仅返回处于展示状态的曲目记录及允许对外公开的播放字段
     *
     * @param query 分页查询条件
     * @return 公开音乐分页结果
     */
    PageResult<MusicPublicVO> publicItems(PageQueryDTO query);

    /**
     * 分页查询后台音乐曲目列表
     * 要求当前账号具备 ALL 查询数据范围，支持按关键词和展示状态筛选全部曲目
     *
     * @param query 关键词、状态及分页查询条件
     * @return 后台音乐实体分页结果
     */
    PageResult<BlogMusic> listItems(KeywordStatusQueryDTO query);

    /**
     * 根据曲目 ID 查询后台音乐详情
     * 校验 ALL 查询范围并在只读事务中读取完整曲目资料，不存在时返回 404
     *
     * @param id 目标曲目 ID
     * @return 音乐实体详情
     */
    BlogMusic detail(long id);

    /**
     * 新增一条站点音乐曲目
     * 校验 ALL 权限及音频文件引用后落库，并与操作成功日志在同一事务中共同提交
     *
     * @param request 曲目创建写入参数
     * @return 创建成功后的音乐实体
     */
    BlogMusic create(MusicCreateDTO request);

    /**
     * 根据曲目 ID 更新音乐资料
     * 复核原会话及 ALL 数据范围后完整替换允许修改的曲目字段，并记录操作日志
     *
     * @param id 目标曲目 ID
     * @param request 曲目更新写入参数
     * @return 更新后的音乐实体
     */
    BlogMusic update(long id, MusicWriteDTO request);

    /**
     * 批量删除音乐曲目记录
     * 单条与批量操作统一走此入口，所有删除及关联清理在同一事务中原子提交
     *
     * @param items 待删除的曲目 ID 字符串列表
     */
    void deleteBatch(List<String> items);

    /**
     * 批量修改音乐曲目的展示状态
     * 单条与批量操作统一走此入口，全部目标校验通过后统一写入，失败则整批回滚
     *
     * @param items 待变更状态的曲目 ID 字符串列表
     * @param status 目标展示状态值
     */
    void changeStatusBatch(List<String> items, int status);
}
