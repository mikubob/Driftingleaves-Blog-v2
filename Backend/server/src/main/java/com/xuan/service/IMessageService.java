package com.xuan.service;

import com.xuan.dto.DiscussionConversationQueryDTO;
import com.xuan.dto.DiscussionPublicQueryDTO;
import com.xuan.dto.MessageAdminQueryDTO;
import com.xuan.dto.MessageCreateDTO;
import com.xuan.dto.MessageEditDTO;
import com.xuan.dto.MessageOwnQueryDTO;
import com.xuan.result.PageResult;
import com.xuan.vo.DiscussionConversationVO;
import com.xuan.vo.MessagePrivateVO;
import com.xuan.vo.MessagePublicVO;
import jakarta.servlet.http.HttpServletRequest;

import java.util.List;

/**
 * 留言服务接口 - 定义留言板发布、本人管理及后台回复审核管理相关的业务操作方法
 * 涵盖公开与私密留言可见性隔离、算术验证码前置核验、后台直接回复以及级联删除全部子回复的事务控制
 */
public interface IMessageService {

    /**
     * 分页查询留言板公开根留言或指定根留言下的整组回复
     * 无论是匿名访客还是已登录用户，均严格按当前可见范围过滤并统计数量
     *
     * @param query 公开留言分页与筛选条件
     * @return 当前读者可见的留言分页结果
     */
    PageResult<MessagePublicVO> publicMessages(DiscussionPublicQueryDTO query);

    /**
     * 校验算术验证码后发表留言
     * 在开启数据库事务前完成算术验证码核销与可信客户端信息解析，再落库保存留言
     *
     * @param request 留言创建参数（含算术验证码信息）
     * @param httpRequest 当前 HTTP 请求对象
     * @return 创建成功后的私密视图留言记录
     */
    MessagePrivateVO createWithCaptcha(MessageCreateDTO request, HttpServletRequest httpRequest);

    /**
     * 发表留言并处理私密继承与审核策略
     * 以当前登录用户为作者，有效管理员免审其余按站点配置审核，私密属性受全部上级留言约束且仅保存发布时的属地与设备类型
     *
     * @param request 留言创建参数
     * @param ip 已解析的可信客户端 IP
     * @param userAgent 请求携带的 User-Agent 标识
     * @return 创建成功后的私密视图留言记录
     */
    MessagePrivateVO create(MessageCreateDTO request, String ip, String userAgent);

    /**
     * 分页查询当前登录用户发表的留言记录
     * 严格绑定当前登录用户 ID，仅返回本人发表的公开与私密留言
     *
     * @param query 本人留言分页与筛选条件
     * @return 本人留言分页结果
     */
    PageResult<MessagePrivateVO> ownMessages(MessageOwnQueryDTO query);

    /**
     * 删除本人发表的留言及其全部子回复
     * 严格校验归属权，仅允许删除当前登录用户自己的留言并级联清理全部下级回复
     *
     * @param id 待删除的本人留言 ID
     */
    void deleteOwn(long id);

    /**
     * 分页查询后台全部留言列表
     * 默认平铺全部层级，传入 parentId=0 仅查根留言，要求当前账号具备 ALL 查询权限
     *
     * @param query 后台留言分页与筛选条件
     * @return 后台留言分页结果
     */
    PageResult<MessagePrivateVO> adminMessages(MessageAdminQueryDTO query);

    /**
     * 查询指定留言主记录及其整组回复分页
     * 校验当前后台留言查询权限后返回主记录与对应对话树分页数据
     *
     * @param id 目标留言 ID
     * @param query 对话回复分页条件
     * @return 包含主留言及回复分页的会话视图
     */
    DiscussionConversationVO<MessagePrivateVO> conversation(long id, DiscussionConversationQueryDTO query);

    /**
     * 根据留言 ID 查询后台留言详情
     * 要求当前账号具备 ALL 数据范围，在同一只读事务中读取留言详情，不存在时返回 404
     *
     * @param id 目标留言 ID
     * @return 后台留言详情视图
     */
    MessagePrivateVO adminDetail(long id);

    /**
     * 在后台回复指定留言（自动解析 HTTP 请求元信息）
     * 从 HTTP 请求中解析可信客户端 IP 与 User-Agent 后委托核心回复方法保存
     *
     * @param id 被回复的目标留言 ID
     * @param request 回复内容写入参数
     * @param httpRequest 当前 HTTP 请求对象
     * @return 创建成功后的后台回复记录视图
     */
    MessagePrivateVO replyAdmin(long id, MessageEditDTO request, HttpServletRequest httpRequest);

    /**
     * 在后台回复指定留言并持久化客户端属地信息
     * 以实际后台操作者为作者并遵守全部上级留言的私密继承规则，记录本次请求的属地与设备类型
     *
     * @param id 被回复的目标留言 ID
     * @param request 回复内容写入参数
     * @param ip 已解析的可信客户端 IP
     * @param userAgent 请求携带的 User-Agent 标识
     * @return 创建成功后的后台回复记录视图
     */
    MessagePrivateVO replyAdmin(long id, MessageEditDTO request, String ip, String userAgent);

    /**
     * 批量审核后台留言
     * 单条与批量操作统一走此入口，在同一事务中更新审核状态并触发审核后通知，任一失败则整批回滚
     *
     * @param items 待审核的留言 ID 字符串列表
     * @param status 目标审核状态值
     */
    void reviewBatch(List<String> items, int status);

    /**
     * 批量删除后台留言及其全部子回复
     * 单条与批量操作统一走此入口，级联删除所有下级回复，任一失败则整批回滚
     *
     * @param ids 待删除的留言 ID 字符串列表
     */
    void deleteBatch(List<String> ids);
}
