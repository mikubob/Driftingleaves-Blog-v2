/**
 * 通知同源标签页重新核验会话，消息只表示会话发生变化。
 * @param {string} site 站点代号
 * @param {Function} recheck 收到通知后的核验函数
 * @returns {object} 变化通知和释放通道的方法
 */
export function syncSession(site, recheck) {
  const channel = typeof globalThis.window?.BroadcastChannel === 'function'
    ? new window.BroadcastChannel('dl-' + site + '-session-changed') : null
  if (channel) {
    channel.onmessage = recheck
  }
  return {
    notify: () => channel?.postMessage(null),
    close: () => channel?.close(),
  }
}

/**
 * 重载页面以丢弃旧账号的界面和待提交内容。
 * @returns {void}
 */
export function reloadSessionPage() {
  if (globalThis.window && window.location.pathname !== '/oauth/complete') {
    window.location.reload()
  }
}
