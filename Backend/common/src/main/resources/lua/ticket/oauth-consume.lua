-- 核对并一次性消费第三方授权流程记录。
-- 1. KEYS[1] 为授权记录键，ARGV[1] 为调用方读取过的完整记录。
-- 2. 记录仍一致时删除并返回删除数量，否则保留记录并返回 0。

if redis.call('GET',KEYS[1]) == ARGV[1] then return redis.call('DEL',KEYS[1]) else return 0 end
