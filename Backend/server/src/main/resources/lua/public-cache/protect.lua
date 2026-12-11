-- 为受写入影响的公开缓存登记写保护。
-- 1. KEYS 按缓存域成对传入，每对为版本键和写保护集合键。
-- 2. ARGV[1] 为本次保护标记（也用作新版本），ARGV[2] 为当前时间，ARGV[3] 为保护截止时间，ARGV[4] 为集合有效期，时间均用毫秒。
-- 3. 逐域轮换版本，清除到期保护，再登记本次保护并刷新集合有效期。成功返回 1。

for index = 1, #KEYS, 2 do
    local writers = KEYS[index + 1]
    redis.call('SET', KEYS[index], ARGV[1])
    redis.call('ZREMRANGEBYSCORE', writers, '-inf', ARGV[2])
    redis.call('ZADD', writers, ARGV[3], ARGV[1])
    redis.call('PEXPIRE', writers, ARGV[4])
end
return 1
