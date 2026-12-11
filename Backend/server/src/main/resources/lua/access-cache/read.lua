-- 同时读取授权缓存版本和缓存值。
-- 1. KEYS[1] 为版本键，KEYS[2] 为缓存值键，不使用 ARGV。
-- 2. 返回版本和值组成的列表。版本缺失时返回字符串 0，缓存缺失时返回空字符串。

local ver = redis.call('GET', KEYS[1]) or '0'
local val = redis.call('GET', KEYS[2]) or ''
return {ver, val}
