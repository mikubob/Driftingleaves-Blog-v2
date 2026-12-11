-- 轮换公开缓存版本，并释放本次操作的写保护。
-- 1. KEYS[1] 为版本键，KEYS[2] 为写保护集合键。
-- 2. ARGV[1] 为新版本，ARGV[2] 为待释放的保护标记，空字符串表示无需释放。
-- 3. 更新版本后按需移除指定标记，保留其他写保护，成功返回 1。

redis.call('SET', KEYS[1], ARGV[1])
if ARGV[2] ~= '' then redis.call('ZREM', KEYS[2], ARGV[2]) end
return 1
