package com.xuan.constant;

import java.util.ListResourceBundle;

/**
 * 参数校验消息资源类 - 提供 Jakarta Validation 默认约束提示与业务表单专用校验文案
 * 继承 ListResourceBundle，按消息键统一维护中文化校验提示并保留校验器占位符。
 */
public final class ValidationMessages extends ListResourceBundle {

    /**
     * 密码长度与字节数约束的通用提示文案（8 至 64 个字符，UTF-8 总长不超过 72 字节）
     */
    public static final String PASSWORD = "请填写 8 至 64 个字符，密码总长不能超过 72 字节。使用汉字或表情时请适当缩短。";

    /**
     * 返回校验消息键与提示文案的二维映射表
     * 按标准约束注解和业务表单用途提供中文化提示，保留校验器需动态替换的参数占位符。
     *
     * @return 消息键与对应提示文案组成的二维数组
     */
    @Override
    protected Object[][] getContents() {
        return new Object[][] {
                {"jakarta.validation.constraints.NotNull.message", "不能为空，请填写或选择"},
                {"jakarta.validation.constraints.NotBlank.message", "不能为空或只填写空格"},
                {"jakarta.validation.constraints.Email.message", "请输入有效的邮箱地址"},
                {"jakarta.validation.constraints.Size.message", "长度或数量应在 {min} 到 {max} 之间"},
                {"jakarta.validation.constraints.Min.message", "不能小于 {value}"},
                {"jakarta.validation.constraints.Max.message", "不能大于 {value}"},
                {"jakarta.validation.constraints.DecimalMin.message", "不能小于 {value}"},
                {"jakarta.validation.constraints.DecimalMax.message", "不能大于 {value}"},
                {"jakarta.validation.constraints.Pattern.message", "格式不正确，请按页面说明填写"},
                {"jakarta.validation.constraints.AssertTrue.message", "请检查填写内容后重新提交"},
                {"jakarta.validation.constraints.NotEmpty.message", "请至少填写或选择一项"},
                {"jakarta.validation.constraints.Digits.message", "整数部分最多 {integer} 位，小数部分最多 {fraction} 位"},
                {"validation.password", PASSWORD},
                {"validation.formRefresh", "表单内容未完整提交，请刷新页面后重试。"},
                {"validation.formReopen", "表单内容未完整提交，请重新打开编辑窗口后重试。"},
                {"validation.menuReopen", "菜单设置未完整提交，请重新打开菜单编辑窗口后重试。"},
                {"validation.visitorRefresh", "无法识别当前访客，请刷新页面后重试。"},
                {"validation.lyricAndDuration", "请同时填写或清空歌词地址和格式。时长请填写整数秒。"},
                {"validation.experienceDatesAndContent", "请选择 1000 至 9999 年内的日期，结束日期不能早于开始日期。正文不能超过 65,535 字节。"},
                {"validation.descriptionReopen", "描述未完整提交，请重新打开编辑窗口后重试；描述留空可清除已有内容。"},
                {"validation.blockEndRequired", "请选择封禁结束时间，或明确勾选永久封禁。"},
                {"validation.menuType", "请选择目录、页面或按钮"},
                {"validation.dataScope", "请选择全部数据或本人数据"},
                {"validation.site", "请选择主页、博客或简历站点"},
                {"validation.lyricFormat", "请选择 LRC、JSON 或 TXT 歌词格式。"},
                {"validation.profileChanges", "请至少修改一项个人资料，昵称不能为空。"},
                {"validation.menuParentAndVisibility", "上级菜单和显示设置未完整提交，请重新打开菜单编辑窗口后重试。"},
                {"validation.invalidSelection", "所选记录无效，请刷新列表后重新选择。"},
                {"validation.invalidSelectionRefresh", "所选记录无效，请刷新页面后重新选择"},
                {"validation.duplicateTags", "同一标签不能重复选择。"},
                {"validation.duplicateRoles", "同一角色不能重复选择。"},
                {"validation.duplicateGrants", "同一权限或菜单不能重复选择，请取消重复项后重试。"},
                {"validation.duplicateRecords", "同一条记录不能重复选择，请取消重复项后重试。"},
                {"validation.permissionCode", "请用冒号分隔模块、资源和操作，例如 blog:article:query。"},
                {"validation.username", "请填写 3 至 64 个字符，仅可使用字母、数字和下划线。"},
                {"validation.newEmailCode", "请填写新邮箱收到的 6 位数字验证码。"},
                {"validation.emailCode", "请填写邮件中的 6 位数字验证码。"},
                {"validation.lowercaseCode32", "请以小写字母开头，只使用小写字母、数字或下划线，最多 32 个字符。"},
                {"validation.lowercaseCode64", "请以小写字母开头，只使用小写字母、数字或下划线，最多 64 个字符。"},
                {"validation.letterCode64", "请以字母开头，只使用字母、数字或下划线，最多 64 个字符。"},
                {"validation.verificationTicket", "验证凭证无效，请重新发起验证"},
                {"validation.userDetailsReopen", "邮箱、头像或简介未完整提交，请重新打开用户编辑窗口后重试。"},
                {"validation.month", "请使用年-月格式，例如 2026-11。"},
                {"validation.onlineBrowserRefresh", "无法识别当前浏览器，请刷新页面后重新连接。"},
                {"validation.code100", "只可使用字母、数字、冒号、下划线或连字符，最多 100 个字符。"},
                {"validation.code32", "只可使用字母、数字、冒号、下划线或连字符，最多 32 个字符。"},
                {"validation.code64", "只可使用字母、数字、冒号、下划线或连字符，最多 64 个字符。"},
                {"validation.slug", "请使用字母或数字，以单个连字符分隔词语。"},
                {"validation.invalidOrDuplicateRecords", "所选记录无效或重复，请刷新列表后重新选择。"}
        };
    }
}
