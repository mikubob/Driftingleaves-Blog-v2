-- 更新授权缓存版本并移除旧值。
-- 1. KEYS[1] 为版本键，KEYS[2] 为缓存值键，ARGV[1] 为版本有效期（毫秒）。
-- 2. 递增版本并刷新其有效期，再删除缓存值，返回新版本。

local ver = redis.call('INCR', KEYS[1])
redis.call('PEXPIRE', KEYS[1], ARGV[1])
redis.call('DEL', KEYS[2])
return ver
