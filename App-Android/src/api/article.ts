import { apiBaseUrl, nativeSession, observeUpload, parseReply, SessionError } from '@/lib/api-client';

export type ArticleStatus = 0 | 1 | 2;
export type ArticleFilters = {
  status: ArticleStatus | null;
  visibility: 1 | 2 | null;
  categoryId: string;
  tagId: string;
  authorId: string;
};
export type ArticleCategory = { categoryId: string; categoryName: string };
export type ArticleTag = { tagId: string; tagName: string };
export type ArticleFields = {
  title: string;
  slug: string;
  summary: string;
  categoryId: string | null;
  coverUrl: string | null;
  articleType: 1 | 2 | 3;
  originalUrl: string | null;
  visibility: 1 | 2;
  isTop: 0 | 1;
  allowComment: 0 | 1;
  markdownContent: string;
  tagIds: string[];
};
export type ArticleRow = Pick<ArticleFields, 'title' | 'slug' | 'articleType' | 'visibility'> & {
  articleId: string;
  authorId: string;
  author?: { userId: string; nickname: string } | null;
  status: ArticleStatus;
  summary?: string | null;
  coverUrl?: string | null;
  isTop?: 0 | 1;
  allowComment?: 0 | 1;
  viewCount?: string;
  likeCount?: string;
  commentCount?: string;
  publishTime?: string | null;
  deletedAt?: string | null;
  createTime?: string;
  updateTime?: string;
  category: ArticleCategory | null;
  tags: ArticleTag[];
};
export type ArticleDetail = ArticleRow & ArticleFields & { deletedAt: string | null };
export type ArticleRevisionTarget = { id: string; revision: string };

type Page<T> = { page: number; pageSize: number; total: string; totalPages: string; records: T[] };

/** 分页查询文章列表，按状态、可见性、分类、标签、作者与关键词筛选。 */
export async function readArticles(
  generation: string,
  page: number,
  filters: ArticleFilters,
  keyword: string,
  trash: boolean,
) {
  const query = new URLSearchParams({
    page: String(page),
    pageSize: '20',
    trash: trash ? '1' : '0',
  });
  for (const [key, value] of Object.entries(filters)) {
    if (value !== null && value !== '') query.set(key, String(value));
  }
  const trimmed = keyword.trim();
  if (trimmed) {
    query.set('keyword', trimmed);
  }
  const { data } = parseReply<Page<ArticleRow>>(
    await nativeSession().adminRequest(apiBaseUrl, generation, 'GET', `/articles?${query.toString()}`, null, null),
  );
  if (data?.page !== page || !Array.isArray(data.records)) {
    throw new SessionError('INVALID_RESPONSE');
  }
  return data;
}

/** 拉取全部分类或标签选项，自动翻页汇总用于文章编辑器选择。 */
export async function readArticleOptions<K extends 'categories' | 'tags'>(generation: string, kind: K) {
  type Option = K extends 'categories' ? ArticleCategory : ArticleTag;
  const records: Option[] = [];
  for (let page = 1; page <= 100000; page++) {
    const { data } = parseReply<Page<Option>>(
      await nativeSession().read(apiBaseUrl, generation, `${kind}?page=${page}&pageSize=100`)
    );
    if (data?.page !== page || !Array.isArray(data.records)) {
      throw new SessionError('INVALID_RESPONSE');
    }
    if (BigInt(data.totalPages) > 100000n) {
      throw new SessionError('PAGE_LIMIT_EXCEEDED');
    }
    records.push(...data.records);
    if (BigInt(page) >= BigInt(data.totalPages)) {
      break;
    }
  }
  return records;
}

/** 校验文章详情或保存响应的数据结构、Location 头与 X-Revision。 */
function articleResult(json: string, expected: 200 | 201, id?: string) {
  const { data, revision, location } = parseReply<ArticleDetail>(json, expected);
  const expectedLocation = data ? `/api/v1/admin/articles/${data.articleId}` : '';
  const validLocation = expected !== 201 || location === expectedLocation || location?.endsWith(expectedLocation);
  if (!data || typeof data.articleId !== 'string' || !/^[1-9]\d{0,18}$/.test(data.articleId) ||
      (id && id !== data.articleId) || !revision || !validLocation || !Array.isArray(data.tagIds) ||
      typeof data.markdownContent !== 'string') {
    throw new SessionError('INVALID_RESPONSE');
  }
  return { data, revision };
}

/** 查询单篇文章完整详情及 X-Revision。 */
export async function readArticle(generation: string, id: string) {
  const json = await nativeSession().read(apiBaseUrl, generation, `articles/${id}`);
  return articleResult(json, 200, id);
}

/** 新建或更新文章草稿/正文，更新时携带 If-Revision。 */
export async function saveArticle(generation: string, fields: ArticleFields, saved: { id: string; revision: string } | null) {
  const json = await nativeSession().saveArticle(
    apiBaseUrl, generation, saved?.id ?? null, saved?.revision ?? null, JSON.stringify(fields)
  );
  return articleResult(json, saved ? 200 : 201, saved?.id);
}

/** 发布单篇文章并返回最新版本号。 */
export async function publishArticle(generation: string, id: string, revision: string) {
  const json = await nativeSession().publishArticle(apiBaseUrl, generation, id, revision);
  const { data } = parseReply<{ items: { id: string; revision: string }[] }>(json);
  const item = data?.items?.[0];
  if (item?.id !== id || !item.revision) {
    throw new SessionError('INVALID_RESPONSE');
  }
  return item.revision;
}

/** 批量发布或下架文章，单条同样复用该接口。 */
export async function batchUpdateArticleStatus(
  generation: string,
  items: readonly ArticleRevisionTarget[],
  status: 1 | 2,
): Promise<ArticleRevisionTarget[]> {
  const raw = await nativeSession().adminRequest(
    apiBaseUrl,
    generation,
    'PUT',
    '/articles/batch-status',
    JSON.stringify({ items, status }),
    null,
  );
  const { data } = parseReply<{ items?: ArticleRevisionTarget[] }>(raw);
  if (!data || !Array.isArray(data.items)) {
    throw new SessionError('INVALID_RESPONSE');
  }
  return data.items;
}

/** 批量将文章移入回收站。 */
export async function batchRecycleArticles(
  generation: string,
  items: readonly ArticleRevisionTarget[],
): Promise<void> {
  const raw = await nativeSession().adminRequest(
    apiBaseUrl,
    generation,
    'POST',
    '/articles/batch-recycle',
    JSON.stringify({ items }),
    null,
  );
  parseReply(raw);
}

/** 批量恢复回收站文章，恢复后文章状态变为已下架。 */
export async function batchRestoreArticles(
  generation: string,
  items: readonly ArticleRevisionTarget[],
): Promise<ArticleRevisionTarget[]> {
  const raw = await nativeSession().adminRequest(
    apiBaseUrl,
    generation,
    'POST',
    '/articles/batch-restore',
    JSON.stringify({ items }),
    null,
  );
  const { data } = parseReply<{ items?: ArticleRevisionTarget[] }>(raw);
  if (!data || !Array.isArray(data.items)) {
    throw new SessionError('INVALID_RESPONSE');
  }
  return data.items;
}

/** 批量永久删除回收站文章及其关联数据。 */
export async function batchPermanentDeleteArticles(
  generation: string,
  items: readonly ArticleRevisionTarget[],
): Promise<void> {
  const raw = await nativeSession().adminRequest(
    apiBaseUrl,
    generation,
    'POST',
    '/articles/batch-permanent-delete',
    JSON.stringify({ items }),
    null,
  );
  parseReply(raw);
}

/** 顺序读取所选文章的最新版本，任一条失败中止整批操作。 */
export async function prepareArticleBatchItems(
  generation: string,
  ids: readonly string[],
  shouldCancel?: () => boolean,
): Promise<ArticleRevisionTarget[]> {
  const unique = Array.from(new Set(ids));
  if (unique.length === 0 || unique.length > 100) {
    throw new SessionError('VALIDATION_ERROR');
  }
  const items: ArticleRevisionTarget[] = [];
  for (const id of unique) {
    if (shouldCancel?.()) {
      throw new SessionError('ABORTED');
    }
    const { revision } = await readArticle(generation, id);
    items.push({ id, revision });
  }
  return items;
}

/** 打开系统图片选择器选取文章封面或正文图片。 */
export function pickArticleImage(generation: string) {
  return nativeSession().pickArticleImage(generation);
}

/** 上传文章封面或正文插图，返回服务端文件 ID。 */
export async function uploadArticleImage(
  generation: string,
  uri: string,
  cover: boolean,
  onProgress: (percentage: number) => void,
) {
  const json = await observeUpload(
    (session, uploadId) => session.uploadArticleImage(apiBaseUrl, generation, uri, cover, uploadId),
    onProgress,
  );
  const { data } = parseReply<{ fileId: string }>(json, 201);
  if (typeof data?.fileId !== 'string' || !/^[1-9]\d{0,18}$/.test(data.fileId)) {
    throw new SessionError('INVALID_RESPONSE');
  }
  return data.fileId;
}
