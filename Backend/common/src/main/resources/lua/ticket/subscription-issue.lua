-- 同时保存订阅确认凭证和当前轮次。
-- 1. KEYS[1] 为确认凭证键，KEYS[2] 为当前轮次键。
-- 2. ARGV[1] 为凭证内容，ARGV[2] 为新轮次。
-- 3. 覆盖两条记录，有效期均为 86400 秒，成功返回 1。

redis.call('SET',KEYS[1],ARGV[1],'EX',86400)
redis.call('SET',KEYS[2],ARGV[2],'EX',86400)
return 1
