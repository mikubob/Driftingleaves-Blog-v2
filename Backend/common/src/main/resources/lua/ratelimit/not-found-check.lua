-- 404 异常扫描检测与自动临时封禁脚本
-- 用途：检查客户端是否处于 404 高频扫描封禁期，并在记录模式下原子统计 404 次数与触发自动封禁
-- KEYS[1]：固定窗口内的 404 请求计数键
-- KEYS[2]：客户端临时封禁标记键
-- ARGV[1]：操作类型，'record' 时记录本次 404 并检查是否超限，其他值仅检查当前封禁状态
-- ARGV[2]：404 计数窗口时长（单位：秒）
-- ARGV[3]：单窗口允许的最大 404 次数上限
-- ARGV[4]：触发自动封禁后的封禁时长（单位：秒）
-- 返回值：0 表示未封禁且未触发新封禁；大于 0 表示剩余封禁秒数（至少 1 秒）

-- 1. 检查封禁键状态，若键存在（TTL 不等于 -2）则直接返回剩余封禁秒数
local remaining = redis.call('TTL', KEYS[2])
if remaining ~= -2 then return math.max(remaining, 1) end
-- 2. 脚本业务：仅在 record 模式下累计 404 请求次数并判断是否触发封禁
if ARGV[1] == 'record' then
    -- 2.1. 递增 404 计数，首次计数时设置统计窗口过期时间
    local count = redis.call('INCR', KEYS[1])
    if count == 1 then redis.call('EXPIRE', KEYS[1], ARGV[2]) end
    -- 2.2. 超过单窗口允许上限时写入临时封禁键并返回封禁秒数
    if count > tonumber(ARGV[3]) then
        redis.call('SET', KEYS[2], '1', 'EX', ARGV[4])
        return tonumber(ARGV[4])
    end
end
-- 3. 未处于封禁期且未触发封禁，返回 0 表示放行
return 0
