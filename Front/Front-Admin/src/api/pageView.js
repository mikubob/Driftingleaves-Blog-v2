import { request } from '../utils/request.js'

export const resource = '/admin/page-views'

/** 批量删除浏览记录。 */
export function deleteBatch(body) {
  return request(`${resource}/batch-delete`, { method: 'POST', body })
}
