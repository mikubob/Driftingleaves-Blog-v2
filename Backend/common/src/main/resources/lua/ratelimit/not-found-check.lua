-- 检查访问限制，并在需要时记录页面不存在的请求。
-- 1. KEYS[1] 为计数键，KEYS[2] 为限制键，ARGV[1] 为操作类型，record 才计数。
-- 2. 已有访问限制时直接返回剩余秒数，至少 1 秒。
-- 3. 60 秒内计数超过 20 次时限制 86400 秒并返回该时长，未限制返回 0。

local remaining = redis.call('TTL', KEYS[2])
if remaining ~= -2 then return math.max(remaining, 1) end
if ARGV[1] == 'record' then
    local count = redis.call('INCR', KEYS[1])
    if count == 1 then redis.call('EXPIRE', KEYS[1], 60) end
    if count > 20 then
        redis.call('SET', KEYS[2], '1', 'EX', 86400)
        return 86400
    end
end
return 0
