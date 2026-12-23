package com.xuan.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;
import java.util.List;

/**
 * 讨论会话视图对象 - 用于封装返回给前端的主记录及分页回复会话数据
 * 包含根主记录、当前页分页参数、回复总数与总页数（均以字符串返回且总数不含主记录）以及当前页回复列表，适用于评论和留言的楼中楼对话展示场景。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class DiscussionConversationVO<T> implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 会话主记录（根记录）
     */
    private T root;

    /**
     * 当前页码
     */
    private int page;

    /**
     * 每页条数
     */
    private int pageSize;

    /**
     * 回复总数（十进制字符串，不包含主记录）
     */
    private String total;

    /**
     * 总页数（十进制字符串）
     */
    private String totalPages;

    /**
     * 当前页回复记录列表
     */
    private List<T> records;
}
