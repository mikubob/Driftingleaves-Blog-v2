package com.xuan.dto;

import com.xuan.validation.TextLength;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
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
 * 提交后台留言回复，只接收正文、格式和回复通知设置。
 */
@Data
@NoArgsConstructor
public class MessageEditDTO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    // 内容
    @NotNull
    @TextLength(min = 1, max = 2000)
    private String content;

    // 内容格式
    @NotNull
    @Min(0)
    @Max(1)
    private Integer contentFormat;

    // 是否开启回复通知
    @NotNull
    @Min(0)
    @Max(1)
    private Integer notifyReply;

    /** 请求中显式提交的字段名，用于区分漏传和传入 null。 */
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
