-- Redis XGROUP MKSTREAM; only the documented BUSYGROUP condition is ignored.
local result = redis.pcall('XGROUP', 'CREATE', KEYS[1], ARGV[1], '0', 'MKSTREAM')
if type(result) == 'table' and result.err and not string.find(result.err, 'BUSYGROUP') then return redis.error_reply(result.err) end
return 1
