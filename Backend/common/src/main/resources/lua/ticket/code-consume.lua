-- 一次性取出图形、算术或邮件验证码。
-- 1. KEYS[1] 为验证码存储键，不使用 ARGV。
-- 2. 读取后立即删除键，返回原验证码。键不存在时返回空值。

local code = redis.call('GET', KEYS[1])
redis.call('DEL', KEYS[1])
return code
