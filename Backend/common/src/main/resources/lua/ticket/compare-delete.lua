-- 核对并一次性消费在线连接或第三方授权凭证。
-- 1. KEYS[1] 为连接凭证键，ARGV[1] 为调用方读取过的完整凭证内容。
-- 2. 内容一致时删除并返回 1，否则保留凭证并返回 0。

if redis.call('GET',KEYS[1]) ~= ARGV[1] then return 0 end
redis.call('DEL',KEYS[1])
return 1
