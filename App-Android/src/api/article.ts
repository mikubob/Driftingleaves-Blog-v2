import { apiBaseUrl, nativeSession, parseReply, SessionError } from '@/lib/api-client';

export type ArticleStatus = 0 | 1 | 2;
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
  status: ArticleStatus;
  category: ArticleCategory | null;
  tags: ArticleTag[];
};
export type ArticleDetail = ArticleRow & ArticleFields & { deletedAt: string | null };

type Page<T> = { page: number; totalPages: string; records: T[] };

export async function readArticles(generation: string, page: number, status: ArticleStatus | null, keyword: string) {
  const { data } = parseReply<Page<ArticleRow>>(
    await nativeSession().readArticles(apiBaseUrl, generation, page, status, keyword)
  );
  if (data?.page !== page || !Array.isArray(data.records)) {
    throw new SessionError('INVALID_RESPONSE');
  }
  return data;
}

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
    records.push(...data.records);
    if (page >= Number(data.totalPages)) {
      break;
    }
  }
  return records;
}

function articleResult(json: string, expected: 200 | 201, id?: string) {
  const { data, revision } = parseReply<ArticleDetail>(json, expected);
  if (!data || typeof data.articleId !== 'string' || !/^[1-9]\d{0,18}$/.test(data.articleId) ||
      (id && id !== data.articleId) || !revision || !Array.isArray(data.tagIds) ||
      typeof data.markdownContent !== 'string') {
    throw new SessionError('INVALID_RESPONSE');
  }
  return { data, revision };
}

export async function readArticle(generation: string, id: string) {
  const json = await nativeSession().read(apiBaseUrl, generation, `articles/${id}`);
  return articleResult(json, 200, id);
}

export async function saveArticle(generation: string, fields: ArticleFields, saved: { id: string; revision: string } | null) {
  const json = await nativeSession().saveArticle(
    apiBaseUrl, generation, saved?.id ?? null, saved?.revision ?? null, JSON.stringify(fields)
  );
  return articleResult(json, saved ? 200 : 201, saved?.id);
}

export async function publishArticle(generation: string, id: string, revision: string) {
  const json = await nativeSession().publishArticle(apiBaseUrl, generation, id, revision);
  const { data } = parseReply<{ items: { id: string; revision: string }[] }>(json);
  const item = data?.items?.[0];
  if (item?.id !== id || !item.revision) {
    throw new SessionError('INVALID_RESPONSE');
  }
  return item.revision;
}

export function pickArticleImage(generation: string) {
  return nativeSession().pickArticleImage(generation);
}

export async function uploadArticleImage(generation: string, uri: string, cover: boolean) {
  const json = await nativeSession().uploadArticleImage(apiBaseUrl, generation, uri, cover);
  const { data } = parseReply<{ fileId: string }>(json, 201);
  if (typeof data?.fileId !== 'string' || !/^[1-9]\d{0,18}$/.test(data.fileId)) {
    throw new SessionError('INVALID_RESPONSE');
  }
  return data.fileId;
}

export async function readArticleImage(generation: string, id: string, fileId: string) {
  const json = await nativeSession().readArticleImage(apiBaseUrl, generation, id, fileId);
  const { data } = parseReply<string>(json);
  if (!data?.startsWith('data:image/')) {
    throw new SessionError('INVALID_RESPONSE');
  }
  return data;
}
