import { deleteResourceBatch, getResourceDetail, reviewResourceBatch } from './resource.js'

export const resource = '/admin/comments'

/** 查询评论详情。 */
export function getDetail(id, signal) {
  return getResourceDetail(resource, id, signal)
}

/** 批量删除评论。 */
export function deleteBatch(body) {
  return deleteResourceBatch(resource, body)
}

/** 批量审核评论。 */
export function review(body) {
  return reviewResourceBatch(resource, body)
}
