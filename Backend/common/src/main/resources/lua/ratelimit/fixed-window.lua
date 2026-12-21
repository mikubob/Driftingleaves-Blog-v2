-- 检查固定时间窗口并记录本次请求。
-- 1. KEYS 为各维度的计数键，ARGV[1] 为 check（只读）或 consume（扣减），ARGV[2] 为窗口秒数，ARGV[3] 起按键顺序传入阈值。
-- 2. 先检查所有计数。任一维度达到阈值就不计入本次请求，返回最长等待时间，至少 1 秒。
-- 3. 全部通过后递增计数，只在首次计数时设置过期时间，并返回 0。

local ttl = 0
for i, key in ipairs(KEYS) do
    local current = tonumber(redis.call('GET', key) or '0')
    if current >= tonumber(ARGV[i + 2]) then
        ttl = math.max(ttl, redis.call('TTL', key), 1)
    end
end
if ttl > 0 or ARGV[1] == 'check' then
    return ttl
end
for _, key in ipairs(KEYS) do
    local n = redis.call('INCR', key)
    if n == 1 then redis.call('EXPIRE', key, ARGV[2]) end
end
return 0
