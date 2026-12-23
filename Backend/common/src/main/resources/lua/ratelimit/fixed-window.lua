-- 固定时间窗口多维度限流脚本
-- 用途：原子校验多个维度的固定窗口计数，全部未超限时按模式记录本次请求
-- KEYS[1..N]：各限流维度对应的 Redis 计数键
-- ARGV[1]：操作模式，'check' 仅检查不计数，'consume' 检查通过后递增计数
-- ARGV[2]：固定时间窗口时长（单位：秒）
-- ARGV[3..N+2]：与 KEYS 按顺序一一对应的单窗口最大允许请求次数
-- 返回值：0 表示放行；大于 0 表示触发限流时建议等待的最长剩余秒数（至少 1 秒）

-- 1. 初始化最大等待秒数
local ttl = 0
-- 2. 脚本业务：先全量检查所有维度的当前计数，任一维度超限则不扣减任何维度
for i, key in ipairs(KEYS) do
    -- 2.1. 获取当前维度在窗口内的累计次数（键不存在视为 0）
    local current = tonumber(redis.call('GET', key) or '0')
    -- 2.2. 达到或超过该维度上限时，累加取最大剩余过期秒数（至少 1 秒）
    if current >= tonumber(ARGV[i + 2]) then
        ttl = math.max(ttl, redis.call('TTL', key), 1)
    end
end
-- 3. 任一维度触发限流或当前为只读检查模式时，直接返回等待秒数
if ttl > 0 or ARGV[1] == 'check' then
    return ttl
end
-- 4. 全部维度校验通过后原子递增计数，仅在首次创建键时设置窗口过期时间
for _, key in ipairs(KEYS) do
    local n = redis.call('INCR', key)
    if n == 1 then redis.call('EXPIRE', key, ARGV[2]) end
end
-- 5. 返回 0 表示本次请求放行
return 0
