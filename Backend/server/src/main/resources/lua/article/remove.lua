-- 永久删除后清理阅读量。KEYS 为计数哈希、待同步集合，ARGV 为文章 ID，返回移除的待同步项数。
redis.call('HDEL', KEYS[1], ARGV[1], 'base:' .. ARGV[1])
return redis.call('SREM', KEYS[2], ARGV[1])
