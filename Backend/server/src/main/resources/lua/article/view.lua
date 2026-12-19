-- 记录一次成功阅读。KEYS 为计数哈希、待同步集合，ARGV 为文章 ID、首次数据库基数。
-- 返回基数和待同步量，用字符串保留无符号大整数精度。
local id = ARGV[1]
redis.call('HSETNX', KEYS[1], 'base:' .. id, ARGV[2])
redis.call('HINCRBY', KEYS[1], id, 1)
redis.call('SADD', KEYS[2], id)
return redis.call('HGET', KEYS[1], 'base:' .. id) .. ':' .. redis.call('HGET', KEYS[1], id)
