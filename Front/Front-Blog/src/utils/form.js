/**
 * 校验密码字符数和 BCrypt 字节限制，不裁剪输入。
 * @param {string} value 原始密码
 * @returns {boolean} 是否符合长度要求
 */
export function validatePassword(value) {
  const length = [...value].length
  return length >= 8 && length <= 64 && new TextEncoder().encode(value).length <= 72
}

