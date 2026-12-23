package com.xuan.service;

import com.xuan.dto.CommentAdminQueryDTO;
import com.xuan.dto.CommentCreateDTO;
import com.xuan.dto.CommentOwnQueryDTO;
import com.xuan.dto.DiscussionConversationQueryDTO;
import com.xuan.dto.DiscussionPublicQueryDTO;
import com.xuan.entity.BlogComment;
import com.xuan.result.PageResult;
import com.xuan.vo.CommentAdminVO;
import com.xuan.vo.CommentOwnVO;
import com.xuan.vo.CommentPublicVO;
import com.xuan.vo.DiscussionConversationVO;
import jakarta.servlet.http.HttpServletRequest;

import java.util.List;

/**
 * 评论服务接口 - 定义文章评论发布、本人管理及后台审核管理相关的业务操作方法
 * 涵盖公开讨论展示、整组回复分页、算术验证码前置核验以及级联删除全部子回复的事务控制
 */
public interface ICommentService {

    /**
     * 分页查询公开文章的评论列表
     * 保留本人待审及驳回记录，并确保父评论及全部上级评论对当前读者可见
     *
     * @param article 目标文章 ID
     * @param query 公开评论分页与筛选条件
     * @return 公开评论分页结果
     */
    PageResult<CommentPublicVO> publicComments(long article, DiscussionPublicQueryDTO query);

    /**
     * 校验算术验证码后发表文章评论
     * 在开启数据库事务前先核销算术验证码并解析可信客户端信息，再执行评论落库
     *
     * @param article 目标文章 ID
     * @param request 评论创建参数（含算术验证码信息）
     * @param httpRequest 当前 HTTP 请求对象
     * @return 创建成功后的本人评论视图
     */
    CommentOwnVO createWithCaptcha(long article, CommentCreateDTO request, HttpServletRequest httpRequest);

    /**
     * 发表文章评论并写入归属与审核状态
     * 以当前登录用户为作者并读取最新评论开关配置，有效管理员或文章本人评论自动免审
     *
     * @param article 目标文章 ID
     * @param request 评论创建参数
     * @param ip 已解析的可信客户端 IP
     * @param userAgent 请求携带的 User-Agent 标识
     * @return 创建成功后的本人评论视图
     */
    CommentOwnVO create(long article, CommentCreateDTO request, String ip, String userAgent);

    /**
     * 分页查询当前登录用户发表的评论列表
     * 仅返回归属本人的评论记录，即便所属文章已下架仍支持查询与管理
     *
     * @param query 本人评论分页与筛选条件
     * @return 本人评论分页结果
     */
    PageResult<CommentOwnVO> ownComments(CommentOwnQueryDTO query);

    /**
     * 删除本人发表的评论及全部子回复
     * 即使当前账号具备 ALL 数据范围，此入口也仅允许删除归属自己的评论
     *
     * @param id 待删除的本人评论 ID
     */
    void deleteOwn(long id);

    /**
     * 永久删除指定文章下的全部评论节点
     * 供文章永久删除流程在同一事务中调用，调用方须提前完成永久删除权限校验
     *
     * @param comments 同一事务内查出的文章全部评论节点列表
     */
    void deleteArticleComments(List<BlogComment> comments);

    /**
     * 分页查询后台评论列表
     * 默认平铺全部层级，传入 parentId=0 时仅查根评论，SELF 范围仅查询本人文章下的评论
     *
     * @param query 后台评论分页与筛选条件
     * @return 权限范围内的后台评论分页结果
     */
    PageResult<CommentAdminVO> adminComments(CommentAdminQueryDTO query);

    /**
     * 查询指定评论主记录及其整组回复分页
     * 按当前账号的后台评论查询权限限定可见范围，支持逐页展开对话树
     *
     * @param id 目标评论 ID
     * @param query 对话回复分页条件
     * @return 包含主评论及回复分页的会话视图
     */
    DiscussionConversationVO<CommentAdminVO> conversation(long id, DiscussionConversationQueryDTO query);

    /**
     * 根据评论 ID 查询后台评论详情
     * 按当前评论查询权限限定数据范围，无权查看或评论不存在时返回 404
     *
     * @param id 目标评论 ID
     * @return 后台评论详情视图
     */
    CommentAdminVO detail(long id);

    /**
     * 批量审核文章评论
     * 单条与批量操作统一走此入口，在同一事务中校验范围并更新状态，任一失败则整批回滚
     *
     * @param items 待审核的评论 ID 字符串列表
     * @param status 目标审核状态值
     */
    void reviewBatch(List<String> items, int status);

    /**
     * 批量删除文章评论及其全部子回复
     * 单条与批量操作统一走此入口，级联清理所有下级回复，任一失败则整批回滚
     *
     * @param ids 待删除的评论 ID 字符串列表
     */
    void moderateBatch(List<String> ids);
}
