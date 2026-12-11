-- 更新已有会话的值并保留原来的有效期。
-- 1. KEYS[1] 为会话键，ARGV[1] 为新会话内容。
-- 2. 先读取剩余时间。键不存在时返回 0，避免重新创建已过期的会话。
-- 3. 写入新值后恢复原来的毫秒级有效期，原键无过期时间时仍不设置，成功返回 1。

local ttl = redis.call('PTTL', KEYS[1])
if ttl == -2 then return 0 end
redis.call('SET', KEYS[1], ARGV[1])
if ttl >= 0 then redis.call('PEXPIRE', KEYS[1], ttl) end
return 1
