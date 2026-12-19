package com.xuan.service;

import com.baomidou.mybatisplus.spring.service.IService;
import com.xuan.dto.LinkApplicationDTO;
import com.xuan.dto.LinkCreateDTO;
import com.xuan.dto.LinkQueryDTO;
import com.xuan.dto.LinkWriteDTO;
import com.xuan.dto.PageQueryDTO;
import com.xuan.entity.BlogFriendLink;
import com.xuan.model.ManualOrderRow;
import com.xuan.result.PageResult;
import com.xuan.vo.AdminLinkVO;
import com.xuan.vo.LinkPublicVO;

import java.util.List;

/**
 * 友情链接业务接口，管理结果直接用于公开展示，写入和成功日志一起提交。
 */
public interface IFriendLinkService extends IService<BlogFriendLink> {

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
     * 查询公开友情链接列表，只查询展示中的友情链接，不返回后台状态。
     *
     * @param query 分页及筛选条件
     */
    PageResult<LinkPublicVO> publicLinks(PageQueryDTO query);

    /**
     * 查询本人的友链申请，没有申请时返回 null。
     *
     */
    BlogFriendLink ownApplication();

    /**
     * 提交待审核申请，按上海自然日累计成功次数。
     *
     * @param request 友链写入参数
     */
    BlogFriendLink submitApplication(LinkApplicationDTO request);

    /**
     * 根据 ID 删除本人的申请，删除后当天已用次数仍保留。
     *
     * @param id 友链 ID
     */
    void deleteOwnApplication(long id);

    /**
     * 分页查询后台友链和申请人，SELF 也可以查看全站友链。
     *
     * @param query 分页及筛选条件
     */
    PageResult<AdminLinkVO> listLinks(LinkQueryDTO query);

    /**
     * 根据 ID 查询友情链接详情，详情在同一个只读事务中读取。
     *
     * @param id 友链 ID
     */
    AdminLinkVO detail(long id);

    /**
     * 新增友情链接，默认待审核，不抓取链接内容，名称和 URL 可以重复。
     *
     * @param request 友链写入参数
     */
    BlogFriendLink create(LinkCreateDTO request);

    /**
     * 根据 ID 更新友情链接，锁住操作者和友情链接后，重新检查原身份、权限，再完整替换资料。
     *
     * @param id 友链 ID
     * @param request 友链写入参数
     */
    BlogFriendLink update(long id, LinkWriteDTO request);

    /**
     * 批量删除友情链接，单条也走此入口，所有数据库修改一起提交。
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
