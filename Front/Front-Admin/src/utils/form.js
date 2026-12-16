/**
 * 将表单中的空白文本转为空值，其他类型保持原样。
 * @param {unknown} value 待检查的值
 * @returns {unknown} 空值或原值
 */
export function nullable(value) {
  return typeof value === 'string' && !value.trim() ? null : value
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

