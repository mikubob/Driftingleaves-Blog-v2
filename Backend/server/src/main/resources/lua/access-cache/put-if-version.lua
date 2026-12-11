-- 在授权缓存版本一致时写入缓存值。
-- 1. KEYS[1] 为版本键，KEYS[2] 为缓存值键。
-- 2. ARGV[1] 为预期版本，ARGV[2] 为新缓存值，ARGV[3] 为有效期（毫秒）。
-- 3. 版本缺失时按 0 比较。不一致返回 0，写入成功返回 1。

local cur = redis.call('GET', KEYS[1]) or '0'
if cur ~= ARGV[1] then return 0 end
redis.call('SET', KEYS[2], ARGV[2], 'PX', ARGV[3])
return 1
