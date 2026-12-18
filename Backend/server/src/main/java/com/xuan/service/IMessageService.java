package com.xuan.service;

import com.baomidou.mybatisplus.spring.service.IService;
import com.xuan.dto.BatchItemDTO;
import com.xuan.dto.DiscussionConversationQueryDTO;
import com.xuan.dto.MessageAdminQueryDTO;
import com.xuan.dto.MessageCreateDTO;
import com.xuan.dto.MessageEditDTO;
import com.xuan.dto.MessageOwnQueryDTO;
import com.xuan.dto.MessagePublicQueryDTO;
import com.xuan.entity.BlogMessage;
import com.xuan.model.ResourceVersion;
import com.xuan.result.PageResult;
import com.xuan.vo.BatchVersionsVO;
import com.xuan.vo.DiscussionConversationVO;
import com.xuan.vo.MessagePrivateVO;
import com.xuan.vo.MessagePublicVO;
import jakarta.servlet.http.HttpServletRequest;

import java.util.List;

/**
 * 留言业务接口，公开、本人和后台操作分别检查可见范围及归属。
 */
public interface IMessageService extends IService<BlogMessage> {

    /**
     * 分页查询根留言或整组回复，未登录和已登录用户都只统计自己能看到的留言。
     *
     * @param query 分页与筛选条件
     * @return 当前读者可见的留言页
     */
    PageResult<MessagePublicVO> publicMessages(MessagePublicQueryDTO query);

    /**
     * 查询匿名留言首页，通过 Spring 代理读取缓存。
     *
     * @return 匿名留言首页
     */
    PageResult<MessagePublicVO> cachedAnonymousHome();

    /**
     * 校验算术验证码并发表留言，验证码在开启数据库事务前完成核验。
     *
     * @param request 留言创建参数
     * @param httpRequest 当前 HTTP 请求
     * @return 新建留言视图
     */
    MessagePrivateVO createWithCaptcha(MessageCreateDTO request, HttpServletRequest httpRequest);

    /**
     * 发表留言，作者取当前登录用户，有效管理员免审，其他用户按配置审核；私密性受全部上级限制，只保存发布时的属地和设备类型。
     *
     * @param request 留言请求参数
     * @param ip 可信客户端 IP
     * @param userAgent 请求的 User-Agent
     * @return 新发表的留言
     */
    MessagePrivateVO create(MessageCreateDTO request, String ip, String userAgent);

    /**
     * 分页查询本人留言，只使用当前登录用户的 ID。
     *
     * @param query 分页与筛选条件
     * @return 本人留言页及前台定位信息
     */
    PageResult<MessagePrivateVO> ownMessages(MessageOwnQueryDTO query);

    /**
     * 根据 ID 查询本人留言及版本，查询他人留言返回 404。
     *
     * @param id 留言 ID
     * @return 本人留言及其版本
     */
    ResourceVersion<MessagePrivateVO> ownDetail(long id);

    /**
     * 根据 ID 删除本人留言及全部子回复，只能选择自己的留言。
     *
     * @param id 留言 ID
     */
    void deleteOwn(long id);

    /**
     * 分页查询后台留言，默认平铺全部层级，传 parentId=0 只查根留言。查询须有 ALL 权限。
     *
     * @param query 分页与筛选条件
     * @return 后台留言页
     */
    PageResult<MessagePrivateVO> adminMessages(MessageAdminQueryDTO query);

    /**
     * 查询主记录及整组回复，按当前查询权限限定范围。
     *
     * @param id 留言 ID
     * @param query 回复分页条件
     * @return 根留言及分页回复
     */
    DiscussionConversationVO<MessagePrivateVO> conversation(long id, DiscussionConversationQueryDTO query);

    /**
     * 根据 ID 查询后台留言及版本，需要 ALL 范围，详情和版本在同一个只读事务中读取。
     *
     * @param id 留言 ID
     * @return 留言详情及其版本
     */
    ResourceVersion<MessagePrivateVO> adminDetail(long id);

    /**
     * 在后台回复留言，从请求中解析可信客户端 IP 与 User-Agent 后保存。
     *
     * @param id 目标留言 ID
     * @param request 回复内容参数
     * @param httpRequest 当前 HTTP 请求
     * @return 新建回复视图
     */
    MessagePrivateVO replyAdmin(long id, MessageEditDTO request, HttpServletRequest httpRequest);

    /**
     * 在后台回复留言，作者取实际操作者，遵守全部上级留言的私密限制，记录本次请求的属地和设备类型。
     *
     * @param id 留言 ID
     * @param request 留言请求参数
     * @param ip 可信客户端 IP
     * @param userAgent 请求的 User-Agent
     * @return 已通过审核的后台回复
     */
    MessagePrivateVO replyAdmin(long id, MessageEditDTO request, String ip, String userAgent);

    /**
     * 批量审核留言，单条也走此入口，任一失败则整批回滚。
     *
     * @param items 目标留言 ID 和对应版本
     * @param status 目标审核状态
     * @return 按请求顺序排列的审核后版本
     */
    BatchVersionsVO reviewBatch(List<BatchItemDTO> items, int status);

    /**
     * 批量删除留言及全部子回复，单条也走此入口，任一失败则整批回滚。
     *
     * @param ids 留言 ID 列表
     */
    void deleteBatch(List<String> ids);
}
