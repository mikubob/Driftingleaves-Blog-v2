-- 检查固定时间窗口是否已经限流。
-- 1. KEYS 为各维度的计数键，ARGV[1] 为统一阈值。
-- 2. 逐个读取计数，达到阈值时取最长的剩余时间，至少等待 1 秒。
-- 3. 未限流返回 0，否则返回需等待的秒数。

local ttl = 0
for _, key in ipairs(KEYS) do
    local n = tonumber(redis.call('GET', key) or '0')
    if n >= tonumber(ARGV[1]) then ttl = math.max(ttl, redis.call('TTL', key), 1) end
end
return ttl
