/**
 * 站点设置接口
 * 按配置键读写站点配置，站长资料通过独立接口维护。
 */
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
  description: string | null;
  updateTime: string;
} & (
  | { configKey: 'site'; configValue: SiteConfigValue; isPublic: 0 | 1 }
  | { configKey: 'comment' | 'message'; configValue: DiscussionConfigValue; isPublic: 0 }
);

export type SiteOwnerProfile = {
  profileId: '1';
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
  const row = value as Record<string, unknown>;
  const fields = row.configValue;
  if (!isValidConfigKey(row.configKey) || !fields || typeof fields !== 'object' || Array.isArray(fields) ||
      typeof row.updateTime !== 'string' || (row.description !== null && typeof row.description !== 'string')) {
    return false;
  }
  const config = fields as Record<string, unknown>;
  if (row.configKey === 'site') {
    return (row.isPublic === 0 || row.isPublic === 1) &&
      typeof config.title === 'string' && typeof config.description === 'string' &&
      typeof config.icp === 'string' && typeof config.publicSecurityRecord === 'string' &&
      (config.startDate === null || typeof config.startDate === 'string');
  }
  return row.isPublic === 0 && typeof config.enabled === 'boolean' && typeof config.reviewRequired === 'boolean';
}

function isValidOwnerProfile(value: unknown): value is SiteOwnerProfile {
  if (!value || typeof value !== 'object') return false;
  const row = value as Partial<SiteOwnerProfile>;
  return row.profileId === '1' && typeof row.nickname === 'string' && typeof row.tagline === 'string';
}

/** 读取后台站点配置列表。 */
export async function readConfigs(generation: string): Promise<ConfigItem[]> {
  const raw = await nativeSession().adminRequest(apiBaseUrl, generation, 'GET', '/configs', null);
  const { data } = parseReply<ConfigItem[]>(raw);
  if (!Array.isArray(data) || !data.every(isValidConfigItem)) {
    throw new SessionError('INVALID_RESPONSE');
  }
  return data;
}

/** 按配置键读取站点配置详情。 */
export async function readConfigDetail(
  generation: string,
  configKey: ConfigKey,
): Promise<{ config: ConfigItem }> {
  if (!isValidConfigKey(configKey)) {
    throw new SessionError('VALIDATION_ERROR');
  }
  const raw = await nativeSession().adminRequest(apiBaseUrl, generation, 'GET', `/configs/${configKey}`, null);
  const { data } = parseReply<ConfigItem>(raw);
  if (!isValidConfigItem(data) || data.configKey !== configKey) {
    throw new SessionError('INVALID_RESPONSE');
  }
  return { config: data };
}

/** 更新指定键的站点配置，保留原字段类型。 */
export async function updateConfig(
  generation: string,
  configKey: ConfigKey,
  payload: {
    configValue: SiteConfigValue | DiscussionConfigValue;
    description: string | null;
    isPublic: 0 | 1;
  },
): Promise<{ config: ConfigItem }> {
  if (!isValidConfigKey(configKey)) {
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
  );
  const { data } = parseReply<ConfigItem>(raw);
  if (!isValidConfigItem(data) || data.configKey !== configKey) {
    throw new SessionError('INVALID_RESPONSE');
  }
  return { config: data };
}

/** 读取站长名片资料。 */
export async function readSiteOwnerProfile(
  generation: string,
): Promise<{ profile: SiteOwnerProfile | null }> {
  const raw = await nativeSession().adminRequest(apiBaseUrl, generation, 'GET', '/home/profile', null);
  const { data } = parseReply<SiteOwnerProfile | null>(raw);
  if (data !== null && !isValidOwnerProfile(data)) {
    throw new SessionError('INVALID_RESPONSE');
  }
  return { profile: data };
}

/** 保存站长名片资料。 */
export async function saveSiteOwnerProfile(
  generation: string,
  payload: SiteOwnerProfilePayload,
): Promise<{ profile: SiteOwnerProfile }> {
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
  );
  const { data } = parseReply<SiteOwnerProfile>(raw);
  if (!isValidOwnerProfile(data)) {
    throw new SessionError('INVALID_RESPONSE');
  }
  return { profile: data };
}
