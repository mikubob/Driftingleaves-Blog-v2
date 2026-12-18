import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { registerHooks } from 'node:module';
import { test } from 'node:test';
import { transformSync } from 'esbuild';

// 仅替换 Expo 桥接，使用真实的响应解析、版本提交和会话逻辑。
const client = new URL('../lib/api-client.ts', import.meta.url);
const hooks = registerHooks({
  resolve(name, context, next) {
    if (name === '@/lib/api-client') {
      return { url: client.href, shortCircuit: true };
    }
    if (name === 'expo' || name === 'expo-constants') {
      const source = 'export default {}; export const requireNativeModule = () => globalThis.contractSession';
      return { url: 'data:text/javascript,' + encodeURIComponent(source), shortCircuit: true };
    }
    return next(name, context);
  },
  load(url, context, next) {
    if (!url.endsWith('.ts')) {
      return next(url, context);
    }
    const { code } = transformSync(readFileSync(new URL(url), 'utf8'), { loader: 'ts', format: 'esm' });
    return { format: 'module', source: code, shortCircuit: true };
  },
});
const { hasNextPage, parseReply } = await import(client.href);
const { failedSummary } = await import('./summary.ts');
const { readGrantIds, submitSystemStatus } = await import('./system.ts');
const { readConfigs, readSiteOwnerProfile } = await import('./config.ts');
const { formatFileSize } = await import('./file.ts');
const { resolveImageUrl } = await import('../lib/image-preview-source.ts');
hooks.deregister();

function ok(data) {
  return JSON.stringify({ status: 200, code: 'OK', revision: '"r1"', data });
}

test('离线时仅保留同一代次的摘要', () => {
  const saved = { generation: 'A', status: 'ready', pendingMessageCount: '12' };
  assert.deepEqual(failedSummary('A', saved), { ...saved, status: 'failed' });
  assert.deepEqual(failedSummary('B', saved), { generation: 'B', status: 'failed' });
  assert.deepEqual(failedSummary('B'), { generation: 'B', status: 'failed' });
});

test('连续保存使用原版本，冲突时不重新取版本覆盖，缺少版本不写入', async (t) => {
  const calls = [];
  globalThis.contractSession = {
    adminRequest(...args) {
      calls.push(args.slice(1));
      return JSON.stringify({ status: 412, code: 'REVISION_CONFLICT' });
    },
  };
  t.after(() => { delete globalThis.contractSession; });
  const items = [{ id: '9007199254740993', revision: '"r1"' }];
  await assert.rejects(submitSystemStatus('A', 'roles', items, false), /REVISION_CONFLICT/);
  await assert.rejects(submitSystemStatus('A', 'users', [{ id: '1' }], true), /INVALID_RESPONSE/);
  assert.deepEqual(calls, [['A', 'PUT', '/roles/batch-status', JSON.stringify({ items, status: 0 }), null]]);
  globalThis.contractSession.adminRequest = (...args) => {
    calls.push(args.slice(1));
    return ok({ items });
  };
  await submitSystemStatus('A', 'users', items, true);
  assert.deepEqual(calls[1], ['A', 'PUT', '/users/batch-enable', JSON.stringify({ items }), null]);
});

test('明确的空授权可以提交，缺失和非法 ID 不会被降级为空', () => {
  assert.deepEqual(readGrantIds([]), []);
  assert.deepEqual(readGrantIds(['9223372036854775807']), ['9223372036854775807']);
  for (const invalid of [undefined, null, [1], ['01'], ['9223372036854775808']]) {
    assert.throws(() => readGrantIds(invalid), /INVALID_RESPONSE/);
  }
});

test('校验分页、嵌套待审列表和大整数，失败不会伪装成空页', () => {
  const page = { page: 1, pageSize: 20, total: '9007199254740993', totalPages: '450359962737050', records: [] };
  assert.deepEqual(parseReply(ok(page)).data, page);
  assert.equal(hasNextPage(99999, page.totalPages), true);
  assert.equal(hasNextPage(100000, page.totalPages), false);
  assert.equal(hasNextPage(1, '0'), false);
  assert.throws(() => parseReply(ok({ items: { ...page, total: 3 } })), /INVALID_RESPONSE/);
  assert.throws(() => parseReply(ok({ userId: 2 })), /INVALID_RESPONSE/);
  assert.throws(() => parseReply('{'), /INVALID_RESPONSE/);
  assert.throws(() => parseReply('{"code":"NETWORK","status":0}'), /NETWORK/);
  assert.equal(formatFileSize('1024'), '1.0 KB');
  assert.equal(formatFileSize('9223372036854775807'), '8796093022208.00 MB');
});

test('站长资料只接受固定主键，评论配置缺失审核策略时报错', async (t) => {
  const profile = { nickname: '站长', tagline: '' };
  let data = { ...profile, profileId: '1' };
  globalThis.contractSession = { adminRequest: () => ok(data) };
  t.after(() => { delete globalThis.contractSession; });
  assert.deepEqual((await readSiteOwnerProfile('A')).profile, data);
  data = { ...profile, profileId: '2' };
  await assert.rejects(readSiteOwnerProfile('A'), /INVALID_RESPONSE/);
  data = [{ configKey: 'comment', configValue: { enabled: true }, description: null, isPublic: 0, updateTime: '2026-01-01T00:00:00.000Z' }];
  await assert.rejects(readConfigs('A'), /INVALID_RESPONSE/);
  data[0].configValue.reviewRequired = false;
  assert.deepEqual(await readConfigs('A'), data);
});

test('头像预览拒绝危险协议和内嵌凭据', () => {
  const base = 'https://admin.example';
  assert.equal(resolveImageUrl('/image', base), base + '/image');
  for (const url of ['javascript:alert(1)', 'file:///local', 'https://user@example.org/a', '//other.example']) {
    assert.equal(resolveImageUrl(url, base), undefined);
  }
});
