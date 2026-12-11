-- 取得公开查询回填时使用的缓存版本。
-- 1. KEYS[1] 为版本键，KEYS[2] 为写保护集合键。
-- 2. ARGV[1] 为初始版本，ARGV[2] 为当前时间（毫秒）。
-- 3. 版本缺失时先初始化，再清除到期保护。仍有写保护时返回空字符串，否则返回当前版本。

local gen = redis.call('GET', KEYS[1])
if not gen then gen = ARGV[1]; redis.call('SET', KEYS[1], gen) end
redis.call('ZREMRANGEBYSCORE', KEYS[2], '-inf', ARGV[2])
if redis.call('ZCARD', KEYS[2]) > 0 then return '' end
return gen
