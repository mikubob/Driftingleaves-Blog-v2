package com.xuan.service;

import com.xuan.dto.LinkApplicationDTO;
import com.xuan.dto.LinkCreateDTO;
import com.xuan.dto.LinkQueryDTO;
import com.xuan.dto.LinkWriteDTO;
import com.xuan.dto.PageQueryDTO;
import com.xuan.entity.BlogFriendLink;
import com.xuan.result.PageResult;
import com.xuan.vo.AdminLinkVO;
import com.xuan.vo.LinkPublicVO;
import com.xuan.vo.ManualOrderVO;

import java.util.List;

/**
 * 友情链接服务接口 - 定义友链公开展示、用户自主申请及后台审核管理相关的业务操作方法
 * 涵盖友链手动排序、每日申请限频、本人申请撤回以及后台增删改与批量审核，写入与操作日志在同一事务内提交
 */
public interface IFriendLinkService {

    /**
     * 查询友情链接的完整手动排序列表
     * 按当前生效排序返回全部友情链接项，供后台拖拽调整展示次序
     *
     * @return 全部友情链接的手动排序视图列表
     */
    List<ManualOrderVO> manualOrder();

    /**
     * 保存全部友情链接的手动排序结果
     * 校验传入 ID 集合完整匹配后在同一事务中更新排序值
     *
     * @param orderedIds 按新顺序排列的完整友链 ID 列表
     */
    void saveManualOrder(List<String> orderedIds);

    /**
     * 分页查询公开展示的友情链接列表
     * 仅返回审核通过并处于展示中的友链记录，过滤后台审核状态等内部字段
     *
     * @param query 分页查询条件
     * @return 公开友情链接分页结果
     */
    PageResult<LinkPublicVO> publicLinks(PageQueryDTO query);

    /**
     * 查询当前登录用户的友链申请记录
     * 仅读取归属当前登录账号的最新申请记录，尚未提交申请时返回 null
     *
     * @return 本人友链申请实体，未申请时返回 null
     */
    BlogFriendLink ownApplication();

    /**
     * 提交当前用户的友情链接申请
     * 创建默认待审核状态的申请记录，并按上海时区自然日统计当日成功提交次数限制
     *
     * @param request 友链申请提交参数
     * @return 创建成功后的待审核友链实体
     */
    BlogFriendLink submitApplication(LinkApplicationDTO request);

    /**
     * 根据友链 ID 删除本人的友链申请
     * 仅允许删除归属当前登录用户的申请记录，删除后当天已消耗的申请配额仍予保留
     *
     * @param id 待删除的本人友链申请 ID
     */
    void deleteOwnApplication(long id);

    /**
     * 分页查询后台友情链接及申请人信息
     * 友链数据全站共享，具备查询权限的 SELF 角色也可查看全站友链列表
     *
     * @param query 后台友链分页及筛选条件
     * @return 后台友情链接视图分页结果
     */
    PageResult<AdminLinkVO> listLinks(LinkQueryDTO query);

    /**
     * 根据友链 ID 查询后台友情链接详情
     * 在同一只读事务中读取友链资料与关联申请人信息，目标不存在时返回 404
     *
     * @param id 目标友链 ID
     * @return 后台友情链接详情视图
     */
    AdminLinkVO detail(long id);

    /**
     * 在后台新增友情链接记录
     * 新增记录默认处于待审核状态且不主动抓取外部网页内容，允许名称和 URL 重复
     *
     * @param request 后台友链创建写入参数
     * @return 创建成功后的友链实体
     */
    BlogFriendLink create(LinkCreateDTO request);

    /**
     * 根据友链 ID 更新友情链接资料
     * 复核原会话与管理权限后完整替换允许修改的友链资料，并与操作日志共同提交
     *
     * @param id 目标友链 ID
     * @param request 友链更新写入参数
     * @return 更新后的友链实体
     */
    BlogFriendLink update(long id, LinkWriteDTO request);

    /**
     * 批量删除友情链接记录
     * 单条与批量操作统一走此入口，所有删除操作在同一事务中原子提交
     *
     * @param items 待删除的友链 ID 字符串列表
     */
    void deleteBatch(List<String> items);

    /**
     * 批量修改友情链接的审核或展示状态
     * 单条与批量操作统一走此入口，全部目标校验通过后统一写入，失败则整批回滚
     *
     * @param items 待变更状态的友链 ID 字符串列表
     * @param status 目标状态值
     */
    void changeStatusBatch(List<String> items, int status);
}
