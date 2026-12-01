-- Adapted from original seckill.lua atomic stock + qualification mutation.
-- Caller first commits SQL failure tombstone while holding voucher row FOR UPDATE.
if redis.call('HGET', KEYS[3], 'state') == 'reserved' then
 redis.call('INCR', KEYS[1])
 redis.call('SREM', KEYS[6], ARGV[1])
 if redis.call('HGET', KEYS[2], ARGV[1]) == ARGV[2] then redis.call('HDEL', KEYS[2], ARGV[1]) end
 redis.call('HSET', KEYS[3], 'state', 'compensated', 'reason', ARGV[5])
 redis.call('XADD', KEYS[5], '*', 'orderId', ARGV[2], 'userId', ARGV[1], 'voucherId', ARGV[6], 'reason', ARGV[5], 'version', '2')
end
redis.call('XACK', KEYS[4], ARGV[3], ARGV[4])
return 1
