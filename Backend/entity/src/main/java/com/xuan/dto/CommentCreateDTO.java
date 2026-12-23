package com.xuan.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;

/**
 * 发表评论请求参数对象 - 封装用户提交文章评论或回复的正文与父级信息
 * 包含纯文本评论内容与可选父级评论 ID，目标文章由路径参数确定、评论作者由当前登录会话确定，不允许请求方指定审核状态，适用于发表文章评论接口
 */
@Data
@NoArgsConstructor
public class CommentCreateDTO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 评论正文内容（纯文本，长度 1-2000 位）
     */
    @NotBlank
    @Size(min = 1, max = 2000)
    private String content;

    /**
     * 父级评论 ID（回复评论时传入，发表根评论时为空）
     */
    private Long parentId;

    /**
     * 设置正文，去掉首尾空白。
     *
     * @param content 请求传入的正文
     */
    public void setContent(String content) {
        this.content = content == null ? null : content.strip();
    }
}
