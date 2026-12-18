import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import { registerHooks } from 'node:module'
import { test } from 'node:test'
import { transformSync } from 'esbuild'

// 只替换原生桥，加载实际文件和音乐接口，检查分流及播放结束通知。
const hooks = registerHooks({
  resolve(specifier, context, nextResolve) {
    if (specifier === '@/lib/api-client') {
      const mock = `
        export const apiBaseUrl = 'https://admin.example/'
        export const nativeSession = () => globalThis.audioTestSession
        export class SessionError extends Error {}
        export const observeUpload = null, parseReply = JSON.parse
      `
      return { url: 'data:text/javascript,' + encodeURIComponent(mock), shortCircuit: true }
    }
    return nextResolve(specifier, context)
  },
  load(url, context, nextLoad) {
    if (url.endsWith('.ts')) {
      const { code } = transformSync(readFileSync(new URL(url), 'utf8'), { loader: 'ts', format: 'esm' })
      return { format: 'module', source: code, shortCircuit: true }
    }
    return nextLoad(url, context)
  },
})
const { extractMusicFileId, musicFilePath, musicPayload, musicDraft, editMusicField, applyAudioDefaults } = await import('../src/api/music.ts')
const { playAdminFileAudio, playNativeAudio, audioErrorText, readAudioMetadata, reparseAudioMetadata } = await import('../src/api/file.ts')
hooks.deregister()

const tags = {
  audioFileId: '601', parseStatus: 'READY', title: '秋日', artist: '林间', album: '四季',
  durationSeconds: 0, coverUrl: musicFilePath('603'), lyricUrl: musicFilePath('602'), lyricType: 'lrc',
}

test('查询和重新解析使用文件版本，拒绝错配的文件和缺失版本', async () => {
  const calls = []
  globalThis.audioTestSession = {
    adminRequest(...args) {
      calls.push(args.slice(1))
      return JSON.stringify({ data: tags, revision: calls.length < 4 ? 'r1' : undefined })
    },
  }
  const result = await readAudioMetadata('g', '601')
  assert.deepEqual(result.data, tags)
  await reparseAudioMetadata('g', '601', result.revision)
  assert.deepEqual(calls, [
    ['g', 'GET', '/files/601/audio-metadata', null, null],
    ['g', 'POST', '/files/601/audio-metadata/reparse', null, 'r1'],
  ])
  await assert.rejects(readAudioMetadata('g', '602'), /INVALID_RESPONSE/)
  await assert.rejects(readAudioMetadata('g', '601'), /INVALID_RESPONSE/)
  await assert.rejects(readAudioMetadata('g', '../601'), /VALIDATION_ERROR/)
})

test('自动填充保留零秒，重新解析保留自定封面和主动清空，支持逐项与全部恢复', () => {
  const initial = applyAudioDefaults(musicDraft(), tags)
  assert.deepEqual(initial, {
    title: '秋日', artist: '林间', album: '四季', duration: '0', cover: tags.coverUrl,
    lyric: tags.lyricUrl, lyricType: 'lrc', overrideFields: [],
  })
  let draft = editMusicField(initial, 'COVER', { cover: 'https://example.org/a.jpg' })
  draft = editMusicField(draft, 'ALBUM', { album: ' ' })
  draft = editMusicField(draft, 'LYRIC', { lyric: '' })
  const updated = { ...tags, parseStatus: 'PARTIAL', title: '冬日' }
  draft = applyAudioDefaults(draft, updated)
  const payload = musicPayload(draft, musicFilePath('601'), 1)
  assert.equal(payload.title, '冬日')
  assert.equal(payload.coverUrl, 'https://example.org/a.jpg')
  assert.equal(payload.album, null)
  assert.equal(payload.lyricUrl, null)
  assert.equal(payload.lyricType, null)
  assert.deepEqual(payload.overrideFields, ['ALBUM', 'COVER', 'LYRIC'])
  draft = applyAudioDefaults(draft, updated, 'LYRIC')
  assert.equal(draft.lyricType, 'lrc')
  assert.equal(draft.lyric, tags.lyricUrl)
  assert.deepEqual(draft.overrideFields, ['ALBUM', 'COVER'])
  assert.deepEqual(applyAudioDefaults(draft, updated, 'ALL'), { ...initial, title: '冬日' })
})

test('更换为外链或解析失败时清除自动值，已保存的人工标题仍可提交', () => {
  const draft = musicDraft({ ...tags, overrideFields: ['TITLE'] })
  for (const data of [null, { ...tags, parseStatus: 'FAILED' }]) {
    const form = applyAudioDefaults(draft, data)
    assert.deepEqual(form, { ...musicDraft(), title: '秋日', overrideFields: ['TITLE'] })
    assert.equal(musicPayload(form, 'https://example.org/a.mp3', 0).title, '秋日')
  }
})

test('只识别本站相对路径和本站完整地址，保留大整数 ID', () => {
  const id = '9007199254740993'
  const path = musicFilePath(id)
  assert.equal(extractMusicFileId(path), id)
  assert.equal(extractMusicFileId('https://admin.example' + path), id)
  assert.equal(extractMusicFileId('https://admin.example.net' + path), null)
  assert.equal(extractMusicFileId(musicFilePath('0')), null)
  assert.equal(extractMusicFileId(path + '?foo=1'), null)
})

test('快速切歌时按请求编号处理结束和超时，失败后移除监听', async (t) => {
  const listeners = new Set()
  const calls = []
  const play = async (...args) => {
    calls.push(args)
    return JSON.stringify({ playing: true })
  }
  globalThis.audioTestSession = {
    addListener(name, listener) {
      assert.equal(name, 'onAudioEnded')
      listeners.add(listener)
      return { remove: () => listeners.delete(listener) }
    },
    playAdminFileAudio: play,
    playAudio: play,
  }
  t.after(() => { delete globalThis.audioTestSession })
  const ended = []
  assert.throws(() => playAdminFileAudio('../1', 'g', () => {}), /VALIDATION_ERROR/)
  await playAdminFileAudio('12', 'g', () => ended.push('first'))
  await playNativeAudio('https://other.example/song', 'g', (error) => ended.push(audioErrorText(error)))
  assert.deepEqual(calls[0].slice(0, -1), ['12', 'g'])
  assert.deepEqual(calls[1].slice(0, -1), ['https://other.example/song', 'g'])
  for (const listener of listeners) listener({ requestId: calls[0][2] })
  assert.deepEqual(ended, ['first'])
  for (const listener of listeners) listener({ requestId: calls[1][2], error: 'AUDIO_TIMEOUT' })
  assert.match(ended[1], /超时/)
  assert.equal(listeners.size, 0)
  globalThis.audioTestSession.playAdminFileAudio = async () => JSON.stringify({
    playing: false, error: 'SESSION_ACCOUNT_CHANGED',
  })
  await assert.rejects(playAdminFileAudio('12', 'old', () => {}), /SESSION_ACCOUNT_CHANGED/)
  assert.equal(listeners.size, 0)
})
