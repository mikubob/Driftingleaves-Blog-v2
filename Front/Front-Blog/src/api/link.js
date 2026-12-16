import { getPage, request } from '../utils/request.js'

/** 分页获取友链。 */
export function getLinkPage(params, signal) {
  return getPage('/blog/links', params, signal)
}

/** 获取当前账号的友链申请。 */
export function getLinkApplication(signal) {
  return request('/blog/me/link-application', { signal })
}

/** 提交友链申请。 */
export function submitLinkApplication(body) {
  return request('/blog/me/link-application', { method: 'POST', body })
}

/** 删除友链申请。 */
export function deleteLinkApplication(linkId) {
  return request(`/blog/me/link-application/${linkId}`, { method: 'DELETE' })
}
