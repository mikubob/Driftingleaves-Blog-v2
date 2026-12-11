-- 在版本一致且没有写保护时回填公开缓存。
-- 1. KEYS[1] 为版本键，KEYS[2] 为写保护集合键，KEYS[3] 为缓存值键。
-- 2. ARGV[1] 为查询开始时的版本，ARGV[2] 为缓存值，ARGV[3] 为有效期，ARGV[4] 为当前时间，时间均用毫秒。
-- 3. 清除到期保护后检查版本和剩余保护，通过时保存并返回 1，否则返回 0。

redis.call('ZREMRANGEBYSCORE', KEYS[2], '-inf', ARGV[4])
if redis.call('GET', KEYS[1]) ~= ARGV[1] or redis.call('ZCARD', KEYS[2]) > 0 then return 0 end
redis.call('SET', KEYS[3], ARGV[2], 'PX', ARGV[3]); return 1
