import { ref } from 'vue'

/**
 * 将表单中的空白文本转为空值，其他类型保持原样。
 * @param {unknown} value 待检查的值
 * @returns {unknown} 空值或原值
 */
export function nullable(value) {
  return typeof value === 'string' && !value.trim() ? null : value
}

/** 字段校验留在当前表单，网络和权限错误交给全局提示。 */
export function useFormError() {
  const formError = ref('')

  function reportFormError(failure) {
    const messages = failure.errors?.map((item) => item.message).filter(Boolean)
    if (messages?.length) {
      formError.value = [...new Set(messages)].join(' ')
      return
    }
    ElMessage.error(failure.message)
  }

  return { formError, reportFormError }
}

/**
 * 校验密码字符数和 BCrypt 字节限制，不裁剪输入。
 * @param {string} value 原始密码
 * @returns {boolean} 密码长度是否合规
 */
export function validatePassword(value) {
  const length = [...value].length
  return length >= 8 && length <= 64 && new TextEncoder().encode(value).length <= 72
}


/**
 * 仅提交本人资料中改动的字段，保留清空操作的 null 和原样输入的验证码。
 * @param {Object} form 当前输入
 * @param {Object} current 已核验的账号资料
 * @returns {Object} 允许 PATCH 的字段
 */
export function profileChanges(form, current) {
  const changes = {}
  if (form.nickname !== current.nickname) {
    changes.nickname = form.nickname
  }
  for (const key of ['avatar', 'intro', 'email']) {
    const value = nullable(form[key])
    if (value !== current[key]) {
      changes[key] = value
    }
  }
  if (changes.email && changes.email.toLowerCase() !== current.email?.toLowerCase()) {
    changes.emailCode = form.emailCode
  }
  return changes
}
