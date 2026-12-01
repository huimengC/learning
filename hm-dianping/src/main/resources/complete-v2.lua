-- Commit-before-ACK: yudao AbstractRedisStreamMessageListener#onMessage.
redis.call('HSET', KEYS[1], 'state', 'completed')
redis.call('XACK', KEYS[2], ARGV[1], ARGV[2])
return 1
