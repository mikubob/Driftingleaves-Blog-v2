/**
 * 表单处理与校验工具模块 - 提供表单空值归一化、字段错误展示、密码规则校验及个人资料差异计算
 * 供后台各类编辑弹窗、登录页与个人资料页复用，保持前后端提交格式和校验规则一致
 */
import { ref } from 'vue'

/**
 * 将纯空白字符串转换为 null，其他类型或非空文本保持原样
 * 适用于可清空的可选字段（如头像、简介、邮箱），明确向后端表达“清空”语义
 *
 * @param {unknown} value 待归一化的字段值
 * @returns {unknown} 空白字符串返回 null，其余返回原值
 */
export function nullable(value) {
  return typeof value === 'string' && !value.trim() ? null : value
}

/**
 * 封装表单级别的错误提示状态与分发逻辑
 * 服务端返回字段级校验错误时去重拼接并展示在表单内部，网络异常或权限错误则交由全局消息条提示
 *
 * @returns {{ formError: import('vue').Ref<string>, reportFormError: (failure: Object) => void }} 表单错误文案与错误处理函数
 */
export function useFormError() {
  /** 展示在当前表单区域内的字段校验错误汇总文案 */
  const formError = ref('')

  /**
   * 根据异常对象结构将错误分流至表单提示或全局消息条
   *
   * @param {Object} failure 请求抛出的错误对象
   * @returns {void}
   */
  function reportFormError(failure) {
    // 1. 提取非空字段级错误提示，存在时去重拼接后留在当前表单内展示
    const messages = failure.errors?.map((item) => item.message).filter(Boolean)
    if (messages?.length) {
      formError.value = [...new Set(messages)].join(' ')
      return
    }
    // 2. 无字段明细的通用错误交由全局消息条弹出提示
    ElMessage.error(failure.message)
  }

  return { formError, reportFormError }
}

/**
 * 校验密码是否满足字符长度和 BCrypt UTF-8 字节上限要求
 * 保留用户输入的首尾空格不做裁剪，使用扩展运算符按 Unicode 码点计数，避免代理对误判长度
 *
 * @param {string} value 原始密码字符串
 * @returns {boolean} 是否同时满足 8~64 个字符且 UTF-8 编码不超过 72 字节
 */
export function validatePassword(value) {
  const length = [...value].length
  return length >= 8 && length <= 64 && new TextEncoder().encode(value).length <= 72
}


/**
 * 计算个人资料表单相对于已核验当前资料的增量变更对象
 * 仅输出真正改动的允许字段，可清空字段转成 null，真正更换邮箱地址（忽略大小写差异）时才附带邮箱验证码
 *
 * @param {Object} form 用户当前编辑中的个人资料表单
 * @param {Object} current 服务端核验过的当前账号资料
 * @returns {Object} 可直接提交给 PATCH /admin/me/profile 的差异字段对象
 */
export function profileChanges(form, current) {
  const changes = {}
  // 1. 仅当昵称发生变化时加入变更集合
  if (form.nickname !== current.nickname) {
    changes.nickname = form.nickname
  }
  // 2. 对比可清空的头像、简介与邮箱字段，空白文本归一化为 null
  for (const key of ['avatar', 'intro', 'email']) {
    const value = nullable(form[key])
    if (value !== current[key]) {
      changes[key] = value
    }
  }
  // 3. 仅在变更为新邮箱地址（非单纯大小写调整且非清空）时原样附带验证码（保留前导零）
  if (changes.email && changes.email.toLowerCase() !== current.email?.toLowerCase()) {
    changes.emailCode = form.emailCode
  }
  return changes
}
