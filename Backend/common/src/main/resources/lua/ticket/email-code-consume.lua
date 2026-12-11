-- 一次性取出邮箱验证码。
-- 1. KEYS[1] 为邮箱验证码存储键，不使用 ARGV。
-- 2. 读取后立即删除键，返回原验证码。键不存在时返回空值。

local code = redis.call('GET', KEYS[1])
redis.call('DEL', KEYS[1])
return code
