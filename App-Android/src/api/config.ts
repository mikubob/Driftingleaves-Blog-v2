import { apiBaseUrl, nativeSession, parseReply, SessionError } from '@/lib/api-client';

export type ConfigKey = 'site' | 'comment' | 'message';

export type SiteConfigValue = {
  title: string;
  description: string;
  icp: string;
  publicSecurityRecord: string;
  startDate: string | null;
};

export type DiscussionConfigValue = {
  enabled: boolean;
  reviewRequired: boolean;
};

export type ConfigItem = {
  configKey: ConfigKey;
  configValue: Record<string, unknown>;
  description: string | null;
  isPublic: 0 | 1;
  updateTime?: string;
};

export type SiteOwnerProfile = {
  ownerId?: string;
  nickname: string;
  tagline: string;
  description: string | null;
  avatar: string | null;
  website: string | null;
  publicEmail: string | null;
  githubUrl: string | null;
  location: string | null;
  createTime?: string;
  updateTime?: string;
};

export type SiteOwnerProfilePayload = {
  nickname: string;
  tagline: string;
  description: string | null;
  avatar: string | null;
  website: string | null;
  publicEmail: string | null;
  githubUrl: string | null;
  location: string | null;
};

const VALID_CONFIG_KEYS = new Set<string>(['site', 'comment', 'message']);

function isValidConfigKey(value: unknown): value is ConfigKey {
  return typeof value === 'string' && VALID_CONFIG_KEYS.has(value);
}

function isValidConfigItem(value: unknown): value is ConfigItem {
  if (!value || typeof value !== 'object') return false;
  const row = value as Partial<ConfigItem>;
  return (
    isValidConfigKey(row.configKey) &&
    !!row.configValue &&
    typeof row.configValue === 'object' &&
    !Array.isArray(row.configValue) &&
    (row.isPublic === 0 || row.isPublic === 1)
  );
}

function isValidOwnerProfile(value: unknown): value is SiteOwnerProfile {
  if (!value || typeof value !== 'object') return false;
  const row = value as Partial<SiteOwnerProfile>;
  return typeof row.nickname === 'string' && typeof row.tagline === 'string';
}

/** 读取后台站点配置列表。 */
export async function readConfigs(generation: string): Promise<ConfigItem[]> {
  const raw = await nativeSession().adminRequest(apiBaseUrl, generation, 'GET', '/configs', null, null);
  const { data } = parseReply<ConfigItem[]>(raw);
  if (!Array.isArray(data) || !data.every(isValidConfigItem)) {
    throw new SessionError('INVALID_RESPONSE');
  }
  return data;
}

/** 按配置键读取站点配置详情与 X-Revision。 */
export async function readConfigDetail(
  generation: string,
  configKey: ConfigKey,
): Promise<{ config: ConfigItem; revision: string }> {
  if (!isValidConfigKey(configKey)) {
    throw new SessionError('VALIDATION_ERROR');
  }
  const raw = await nativeSession().adminRequest(apiBaseUrl, generation, 'GET', `/configs/${configKey}`, null, null);
  const { data, revision } = parseReply<ConfigItem>(raw);
  if (!isValidConfigItem(data) || !revision) {
    throw new SessionError('INVALID_RESPONSE');
  }
  return { config: data, revision };
}

/** 更新指定键的站点配置，保留原字段类型并携带 If-Revision。 */
export async function updateConfig(
  generation: string,
  configKey: ConfigKey,
  revision: string,
  payload: {
    configValue: SiteConfigValue | DiscussionConfigValue;
    description: string | null;
    isPublic: 0 | 1;
  },
): Promise<{ config: ConfigItem; revision: string }> {
  if (!isValidConfigKey(configKey) || !revision) {
    throw new SessionError('VALIDATION_ERROR');
  }
  const raw = await nativeSession().adminRequest(
    apiBaseUrl,
    generation,
    'PUT',
    `/configs/${configKey}`,
    JSON.stringify({
      configValue: payload.configValue,
      description: payload.description,
      isPublic: configKey === 'site' ? payload.isPublic : 0,
    }),
    revision,
  );
  const { data, revision: nextRevision } = parseReply<ConfigItem>(raw);
  if (!isValidConfigItem(data) || !nextRevision) {
    throw new SessionError('INVALID_RESPONSE');
  }
  return { config: data, revision: nextRevision };
}

/** 读取站长名片资料与 X-Revision。 */
export async function readSiteOwnerProfile(
  generation: string,
): Promise<{ profile: SiteOwnerProfile | null; revision: string }> {
  const raw = await nativeSession().adminRequest(apiBaseUrl, generation, 'GET', '/home/profile', null, null);
  const { data, revision } = parseReply<SiteOwnerProfile | null>(raw);
  if (!revision) {
    throw new SessionError('INVALID_RESPONSE');
  }
  if (data !== null && data !== undefined && !isValidOwnerProfile(data)) {
    throw new SessionError('INVALID_RESPONSE');
  }
  return { profile: data ?? null, revision };
}

/** 保存站长名片资料，携带 If-Revision。 */
export async function saveSiteOwnerProfile(
  generation: string,
  revision: string,
  payload: SiteOwnerProfilePayload,
): Promise<{ profile: SiteOwnerProfile; revision: string }> {
  if (!revision) {
    throw new SessionError('VALIDATION_ERROR');
  }
  const raw = await nativeSession().adminRequest(
    apiBaseUrl,
    generation,
    'PUT',
    '/home/profile',
    JSON.stringify({
      nickname: payload.nickname,
      tagline: payload.tagline,
      description: payload.description,
      avatar: payload.avatar,
      website: payload.website,
      publicEmail: payload.publicEmail,
      githubUrl: payload.githubUrl,
      location: payload.location,
    }),
    revision,
  );
  const { data, revision: nextRevision } = parseReply<SiteOwnerProfile>(raw);
  if (!isValidOwnerProfile(data) || !nextRevision) {
    throw new SessionError('INVALID_RESPONSE');
  }
  return { profile: data, revision: nextRevision };
}
