/**
 * 校验验证码标识，使用独立于业务 ID 的 43 位 URL 安全字符。
 * @param {unknown} value 待检查的值
 * @returns {boolean} 是否为有效验证码标识
 */
export const isCaptchaId = (value) => typeof value === 'string' && /^[A-Za-z0-9_-]{43}$/.test(value)

/**
 * 验证码标识独立于业务 ID；只接受 PNG Data URI，不接收外部图片地址。
 * @param {unknown} value 待检查的值
 * @returns {Object} 校验后的验证码信息
 */
export function validateCaptcha(value) {
  if (!value || !isCaptchaId(value.captchaId) || value.expiresIn !== 120
    || typeof value.imageBase64 !== 'string'
    || !/^data:image\/png;base64,[A-Za-z0-9+/]+={0,2}$/.test(value.imageBase64)) {
    throw new Error('验证码响应格式不正确，请重新获取。')
  }
  return value
}

/**
 * 发送图形或算术验证码请求头，图形验证码保留开头的零。
 * @param {Object} headers 请求头集合
 * @param {Object} captcha 验证码标识与输入值
 * @returns {void}
 */
export function setCaptchaHeaders(headers, captcha) {
  if (captcha === undefined) {
    return
  }
  if (!captcha || !isCaptchaId(captcha.captchaId) || typeof captcha.code !== 'string'
    || !/^(?:[0-9]{6}|[0-9]{1,2})$/.test(captcha.code)) {
    throw new Error('请获取验证码并填写图片中的数字或题目答案。')
  }
  headers.set('X-Captcha-Id', captcha.captchaId)
  headers.set('X-Captcha-Code', captcha.code)
}
