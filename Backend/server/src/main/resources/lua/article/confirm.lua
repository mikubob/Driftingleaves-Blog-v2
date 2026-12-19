-- 确认已提交的快照。KEYS 为计数哈希、待同步集合，ARGV 为文章 ID、旧基数、已写增量、新基数。
-- 基数变化说明已有任务确认或文章已删除，返回 0；成功扣减返回 1，保留刷库期间的新增阅读。
local id = ARGV[1]
if redis.call('HGET', KEYS[1], 'base:' .. id) ~= ARGV[2] then
    return 0
end
redis.call('HSET', KEYS[1], 'base:' .. id, ARGV[4])
if redis.call('HINCRBY', KEYS[1], id, '-' .. ARGV[3]) == 0 then
    redis.call('SREM', KEYS[2], id)
end
return 1
