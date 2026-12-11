-- 读取当前版本的公开缓存。
-- 1. KEYS[1] 为版本键，KEYS[2] 为写保护集合键。
-- 2. ARGV[1] 为初始版本，ARGV[2] 为缓存键前缀，ARGV[3] 为查询标记，ARGV[4] 为当前时间（毫秒）。
-- 3. 初始化缺失的版本并清除到期保护。仍有写保护时返回两个空字符串，否则返回当前版本和缓存值，未命中时缓存值为空字符串。

local gen = redis.call('GET', KEYS[1])
if not gen then gen = ARGV[1]; redis.call('SET', KEYS[1], gen) end
redis.call('ZREMRANGEBYSCORE', KEYS[2], '-inf', ARGV[4])
if redis.call('ZCARD', KEYS[2]) > 0 then return {'', ''} end
return {gen, redis.call('GET', ARGV[2] .. gen .. ':' .. ARGV[3]) or ''}
