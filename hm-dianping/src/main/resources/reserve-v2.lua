-- Adapted from hmdp seckill.lua; Redis stream-cgroups.tcl verifies Stream semantics.
local existing = redis.call('HGET', KEYS[2], ARGV[1])
if existing then return 'ok:' .. existing end
if redis.call('SISMEMBER', KEYS[5], ARGV[1]) == 1 then return 'legacy' end
local now = redis.call('TIME')
local millis = tonumber(now[1]) * 1000 + math.floor(tonumber(now[2]) / 1000)
if millis < tonumber(ARGV[4]) or millis > tonumber(ARGV[5]) then return 'time' end
local stock = tonumber(redis.call('GET', KEYS[1]))
if not stock or stock <= 0 then return 'stock' end
redis.call('DECR', KEYS[1])
redis.call('HSET', KEYS[2], ARGV[1], ARGV[2])
redis.call('HSET', KEYS[3], 'state', 'reserved', 'voucherId', ARGV[3], 'userId', ARGV[1], 'orderId', ARGV[2])
redis.call('XADD', KEYS[4], '*', 'userId', ARGV[1], 'voucherId', ARGV[3], 'id', ARGV[2], 'version', '2')
return 'ok:' .. ARGV[2]
