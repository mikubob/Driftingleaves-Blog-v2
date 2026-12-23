/**
 * 移动端会话测试
 * 验证资料、权限和菜单的加载顺序，覆盖核验失败和切换账号时的迟到响应。
 */
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { registerHooks } from 'node:module';
import { test } from 'node:test';
import { transformSync } from 'esbuild';

// 仅替换原生桥接，使用真实的响应解析、批量提交和会话逻辑。
const client = new URL('../lib/api-client.ts', import.meta.url);
const hooks = registerHooks({
  resolve(name, context, next) {
    if (name.startsWith('@/')) {
      return { url: new URL('../' + name.slice(2) + '.ts', import.meta.url).href, shortCircuit: true };
    }
    if (['expo', 'expo-constants', 'react-native'].includes(name)) {
      const source = `
        export default { expoConfig: { extra: { apiBaseUrl: 'https://admin.example' } } };
        export const AppState = {};
        export const requireNativeModule = () => globalThis.contractSession;
      `;
      return { url: 'data:text/javascript,' + encodeURIComponent(source), shortCircuit: true };
    }
    return next(name, context);
  },
  load(url, context, next) {
    if (!/\.tsx?$/.test(url)) {
      return next(url, context);
    }
    const { code } = transformSync(readFileSync(new URL(url), 'utf8'), {
      loader: url.endsWith('.tsx') ? 'tsx' : 'ts',
      format: 'esm',
      define: { __DEV__: 'false' },
    });
    return { format: 'module', source: code, shortCircuit: true };
  },
});
const { hasNextPage, parseReply, isSessionEnded, sessionErrorText } = await import(client.href);
const { restoreAccount } = await import('../session/session.tsx');
const { failedSummary } = await import('./summary.ts');
const { readGrantIds, submitSystemBatch, submitSystemStatus } = await import('./system.ts');
const { readConfigs, readSiteOwnerProfile } = await import('./config.ts');
const { formatFileSize, uploadAttachmentFile, readAudioMetadata } = await import('./file.ts');
const { createMusic, musicDraft, musicFilePath, musicPayload, editMusicField } = await import('./music.ts');
const { resolveImageUrl } = await import('../lib/image-preview-source.ts');
const { batchBlockVisitors, batchUnblockVisitors, batchDeleteVisitors } = await import('./visitor.ts');
const { batchUpdateArticleStatus } = await import('./article.ts');
hooks.deregister();

function ok(data) {
  return JSON.stringify({ status: 200, code: 'OK', data });
}

function sessionFixture(t) {
  const operation = { current: 0 };
  const states = [];
  const calls = [];
  const session = {
    identity: () => ({ generation: 'A', userId: '42' }),
    resources: {
      me: () => ok({ userId: '42' }),
      capabilities: () => ok({ roleCodes: [], permissionCodes: [], dataScopes: {} }),
      menus: () => ok([]),
    },
    read(_base, generation, resource) {
      calls.push([generation, resource]);
      return session.resources[resource](generation);
    },
  };
  globalThis.contractSession = session;
  t.after(() => { delete globalThis.contractSession; });
  const restore = () => restoreAccount(operation, (state) => states.push(state));
  return { session, states, calls, restore };
}

test('/me 无版本响应头时，等权限和菜单全部通过才进入后台', async (t) => {
  const { session, states, calls, restore } = sessionFixture(t);
  const menus = Promise.withResolvers();
  session.resources.menus = () => menus.promise;
  const pending = restore();
  await new Promise(setImmediate);
  assert.deepEqual(calls, [['A', 'me'], ['A', 'capabilities'], ['A', 'menus']]);
  assert.ok(states.every((state) => state.phase === 'loading'));
  menus.resolve(ok([]));
  await pending;
  assert.equal(states.at(-1).phase, 'ready');
  assert.equal(states.at(-1).account.user.userId, '42');
});

for (const [resource, response, message] of [
  ['me', { status: 500, code: 'INTERNAL_ERROR' }, '核对本人资料失败，服务器内部出错，请稍后重试'],
  ['capabilities', { status: 502, code: 'INVALID_RESPONSE' }, '加载权限失败，服务器返回的数据格式不正确，请稍后重试'],
  ['capabilities', { status: 200, code: 'OK', data: {} }, '加载权限失败，服务器返回的数据格式不正确，请稍后重试'],
  ['menus', { status: 200, code: 'OK', data: [{ menuType: 'D', children: [null] }] }, '加载菜单失败，服务器返回的数据格式不正确，请稍后重试'],
  ['me', { status: 200, code: 'OK', data: { userId: '43' } }, '核对本人资料失败，服务器返回的账号与本机登录账号不一致，请切换账号后重新登录'],
]) {
  test(`${resource} 返回 ${response.code} 时阻止异常数据进入后台并保留登录凭据`, async (t) => {
    const { session, states, calls, restore } = sessionFixture(t);
    session.resources[resource] = () => JSON.stringify(response);
    const logout = t.mock.fn();
    session.logout = logout;
    await restore();
    assert.equal(logout.mock.callCount(), 0);
    assert.ok(states.slice(0, -1).every((state) => state.phase === 'loading'));
    assert.deepEqual(states.at(-1), { phase: 'retry', generation: 'A', message });
    if (resource === 'me') {
      assert.deepEqual(calls, [['A', 'me']]);
    }
  });
}

test('权限请求先失败，菜单请求确认会话失效并清理凭据后直接进入登录页', async (t) => {
  const { session, states, restore } = sessionFixture(t);
  session.resources.capabilities = () => JSON.stringify({ status: 500, code: 'INTERNAL_ERROR' });
  session.resources.menus = async () => {
    await new Promise(setImmediate);
    session.identity = () => ({ generation: 'B', userId: null });
    return JSON.stringify({ status: 401, code: 'UNAUTHENTICATED' });
  };
  await restore();
  assert.deepEqual(states.at(-1), { phase: 'login', generation: 'B', notice: '会话已失效，请重新登录' });
  assert.ok(states.slice(0, -1).every((state) => state.phase === 'loading'));
});

test('并行读取期间本机换号，旧权限不得用于新账号', async (t) => {
  const { session, states, restore } = sessionFixture(t);
  session.resources.menus = () => {
    session.identity = () => ({ generation: 'B', userId: '43' });
    return ok([]);
  };
  await restore();
  assert.deepEqual(states.at(-1), { phase: 'retry', generation: 'B', message: '登录账号已变化，请重试' });
  assert.ok(states.every((state) => state.phase !== 'ready'));
});

test('新账号已恢复后，旧账号迟到的权限和菜单响应不能再写入状态', async (t) => {
  const { session, states, restore } = sessionFixture(t);
  const previous = Promise.withResolvers();
  const { capabilities, menus } = session.resources;
  session.resources.capabilities = () => previous.promise.then(capabilities);
  session.resources.menus = () => previous.promise.then(menus);
  const pending = restore();
  await new Promise(setImmediate);
  session.identity = () => ({ generation: 'B', userId: '43' });
  session.resources = { me: () => ok({ userId: '43' }), capabilities, menus };
  await restore();
  assert.equal(states.at(-1).account.generation, 'B');
  const count = states.length;
  previous.resolve();
  await pending;
  assert.equal(states.length, count);
  assert.equal(states.at(-1).account.user.userId, '43');
});

test('只有状态和错误码同时匹配才触发会话恢复', () => {
  for (const [status, code, ended] of [
    [401, 'UNAUTHENTICATED', true], [403, 'ACCOUNT_DISABLED', true], [409, 'SESSION_ACCOUNT_CHANGED', true],
    [403, 'FORBIDDEN', false], [401, 'AUTH_FAILED', false], [401, 'SESSION_CHECK_FAILED', false],
    [500, 'UNAUTHENTICATED', false], [409, 'ACCOUNT_DISABLED', false], [400, 'SESSION_ACCOUNT_CHANGED', false],
  ]) {
    assert.throws(() => parseReply(JSON.stringify({ status, code })), (error) => isSessionEnded(error) === ended);
  }
});

test('音频上传后标签接口拒绝有效凭据，仍能用已上传的文件保存一次曲目', async (t) => {
  const calls = [];
  const fileId = '9007199254740993';
  globalThis.contractSession = {
    addListener: () => ({ remove() {} }),
    uploadAdminFile(_base, generation, uri, endpoint, usage) {
      calls.push([generation, uri, endpoint, usage]);
      const data = { fileId, originalName: '秋日.mp3', mimeType: 'audio/mpeg', sizeBytes: '1024' };
      return JSON.stringify({ status: 201, code: 'OK', data });
    },
    adminRequest(_base, generation, method, path, body) {
      calls.push([generation, method, path, body && JSON.parse(body)]);
      if (method === 'GET') return JSON.stringify({ status: 401, code: 'REQUEST_AUTH_REJECTED' });
      return JSON.stringify({ status: 201, code: 'OK', data: { ...JSON.parse(body), musicId: '42' } });
    },
  };
  t.after(() => { delete globalThis.contractSession; });
  const file = await uploadAttachmentFile('A', 'content://song', 'SONG', () => {});
  await assert.rejects(readAudioMetadata('A', file.fileId), (error) =>
    error.code === 'REQUEST_AUTH_REJECTED' && !isSessionEnded(error));
  const draft = editMusicField(musicDraft(), 'TITLE', { title: '秋日' });
  const payload = { ...musicPayload(draft, musicFilePath(file.fileId), 0), status: 1 };
  const { music } = await createMusic('A', payload);
  assert.equal(music.audioUrl, `/api/v1/blog/music/files/${fileId}/content`);
  assert.deepEqual(calls, [
    ['A', 'content://song', 'file', 'SONG'],
    ['A', 'GET', `/files/${fileId}/audio-metadata`, null],
    ['A', 'POST', '/music', payload],
  ]);
});

test('离线时仅保留同一代次的摘要', () => {
  const saved = { generation: 'A', status: 'ready', pendingMessageCount: '12' };
  assert.deepEqual(failedSummary('A', saved), { ...saved, status: 'failed' });
  assert.deepEqual(failedSummary('B', saved), { generation: 'B', status: 'failed' });
  assert.deepEqual(failedSummary('B'), { generation: 'B', status: 'failed' });
});

test('唯一性冲突提示修改名称或标识，不清理会话', () => {
  assert.throws(() => parseReply(JSON.stringify({ status: 409, code: 'UNIQUE_CONFLICT' })), (error) => {
    assert.equal(isSessionEnded(error), false);
    assert.match(sessionErrorText(error, '保存失败'), /已存在/);
    return true;
  });
});

test('批量操作不预取详情，单条和批量操作只传 ID 列表及业务字段', async (t) => {
  const calls = [];
  globalThis.contractSession = {
    adminRequest(_base, _generation, method, path, body) {
      calls.push([method, path, JSON.parse(body)]);
      return JSON.stringify({ status: 200, code: 'OK', data: null });
    },
  };
  t.after(() => { delete globalThis.contractSession; });
  const ids = ['9007199254740993', '2'];
  const visitors = ids.map((visitorId) => ({ visitorId }));
  await submitSystemBatch('A', 'users', ids, 'enable');
  await submitSystemBatch('A', 'roles', ids, 'delete');
  await submitSystemStatus('A', 'roles', ['2'], false);
  await batchUpdateArticleStatus('A', ['2'], 1);
  await batchBlockVisitors('A', visitors, null);
  await batchUnblockVisitors('A', visitors);
  await batchDeleteVisitors('A', ids);
  assert.deepEqual(calls, [
    ['PUT', '/users/batch-enable', { ids }],
    ['POST', '/roles/batch-delete', { ids }],
    ['PUT', '/roles/batch-status', { ids: ['2'], status: 0 }],
    ['PUT', '/articles/batch-status', { ids: ['2'], status: 1 }],
    ['PUT', '/visitors/batch-block', { ids, blockedUntil: null }],
    ['PUT', '/visitors/batch-unblock', { ids }],
    ['POST', '/visitors/batch-delete', { ids }],
  ]);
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
