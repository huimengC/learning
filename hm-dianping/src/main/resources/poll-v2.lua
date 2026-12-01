-- Adapted from Redis stream-cgroups.tcl XCLAIM and yudao Pending resend (retain original ID).
local records = {}
local pending = redis.call('XPENDING', KEYS[1], ARGV[1], '-', '+', 100)
for _, p in ipairs(pending) do
 if tonumber(p[3]) >= tonumber(ARGV[3]) then
  local claimed = redis.call('XCLAIM', KEYS[1], ARGV[1], ARGV[2], ARGV[3], p[1])
  for _, record in ipairs(claimed) do table.insert(records, record) end
 end
end
if #records == 0 then
 local fresh = redis.call('XREADGROUP', 'GROUP', ARGV[1], ARGV[2], 'COUNT', 10, 'STREAMS', KEYS[1], '>')
 if fresh then records = fresh[1][2] end
end
if #records == 0 then return '[]' end
return cjson.encode(records)
