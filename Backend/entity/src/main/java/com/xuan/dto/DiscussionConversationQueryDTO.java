package com.xuan.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;

/**
 * 讨论对话查询请求参数对象 - 封装查询单组评论或留言对话链的分页参数
 * 包含可选页码与每页条数（默认 20，最大 50），未传页码时由服务端自动定位目标记录所在的回复页，适用于讨论上下文定位查询接口
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class DiscussionConversationQueryDTO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 页码（可选，范围 1-100000；未传时定位目标记录所在页）
     */
    @Min(1)
    @Max(100000)
    private Integer page;

    /**
     * 每页条数（范围 1-50，默认 20）
     */
    @Builder.Default
    @Min(1)
    @Max(50)
    private Integer pageSize = 20;

    /**
     * 设置每页条数，传入 null 时使用 20。
     *
     * @param pageSize 请求传入的每页条数
     */
    public void setPageSize(Integer pageSize) {
        this.pageSize = pageSize == null ? 20 : pageSize;
    }
}
