-- 核对并一次性消费当前轮次的订阅确认凭证。
-- 1. KEYS[1] 为确认凭证键，KEYS[2] 为当前轮次键。
-- 2. ARGV[1] 为预期的凭证内容，ARGV[2] 为预期轮次。
-- 3. 均匹配时只删除凭证键并返回 1，否则返回 0。

if redis.call('GET',KEYS[1]) ~= ARGV[1] or redis.call('GET',KEYS[2]) ~= ARGV[2] then return 0 end
redis.call('DEL',KEYS[1])
return 1
