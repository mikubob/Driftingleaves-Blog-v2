import { deleteResourceBatch } from './resource.js'

export const resource = '/admin/page-views'

/** 批量删除浏览记录。 */
export function deleteBatch(body) {
  return deleteResourceBatch(resource, body)
}
