package com.xuan.dto;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.AccessLevel;
import lombok.Data;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.io.Serial;
import java.io.Serializable;
import java.util.HashSet;
import java.util.Set;

/**
 * 留言编辑请求参数对象 - 用于修改留言内容或提交后台留言回复
 * 仅接收正文内容、内容格式和回复通知设置三个字段，所有字段均须显式提交
 */
@Data
@NoArgsConstructor
public class MessageEditDTO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 留言正文内容，长度 1-2000 个字符
     */
    @NotNull
    @Size(min = 1, max = 2000)
    private String content;

    /**
     * 内容格式（0-纯文本，1-Markdown）
     */
    @NotNull
    @Min(0)
    @Max(1)
    private Integer contentFormat;

    /**
     * 是否开启回复通知（0-否，1-是）
     */
    @NotNull
    @Min(0)
    @Max(1)
    private Integer notifyReply;

    /**
     * 请求中显式提交的字段名集合，用于区分漏传与主动传入 null
     */
    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    private final Set<String> present = new HashSet<>();

    /**
     * 设置正文，去掉首尾空白。
     *
     * @param value 请求传入的正文
     */
    public void setContent(String value) {
        present.add("content");
        content = value == null ? null : value.strip();
    }

    /**
     * 设置正文格式，并记录该字段已提交。
     *
     * @param value 请求传入的正文格式
     */
    public void setContentFormat(Integer value) {
        present.add("contentFormat");
        contentFormat = value;
    }

    /**
     * 设置回复通知开关，并记录该字段已提交。
     *
     * @param value 请求传入的回复通知开关
     */
    public void setNotifyReply(Integer value) {
        present.add("notifyReply");
        notifyReply = value;
    }

    /**
     * 检查回复字段是否完整。
     *
     * @return 所需字段是否已显式提交
     */
    @AssertTrue(message = "{validation.formRefresh}")
    public boolean isComplete() {
        return present.size() == 3;
    }
}
