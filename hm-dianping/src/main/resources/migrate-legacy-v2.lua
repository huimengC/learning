-- Controlled cutover only: yudao Pending recovery + Redis XCLAIM original IDs.
if redis.call('EXISTS', KEYS[1]) == 0 then return 0 end
local group = redis.pcall('XGROUP','CREATE',KEYS[1],'g1','0')
if type(group)=='table' and group.err and not string.find(group.err,'BUSYGROUP') then return redis.error_reply(group.err) end
local records={}
for _,p in ipairs(redis.call('XPENDING',KEYS[1],'g1','-','+',100)) do
 for _,record in ipairs(redis.call('XCLAIM',KEYS[1],'g1',ARGV[1],0,p[1])) do table.insert(records,record) end
end
if #records==0 then
 local fresh=redis.call('XREADGROUP','GROUP','g1',ARGV[1],'COUNT',100,'STREAMS',KEYS[1],'>')
 if fresh then records=fresh[1][2] end
end
for _,record in ipairs(records) do
 local fields=record[2];local data={}
 for i=1,#fields,2 do data[fields[i]]=fields[i+1] end
 local reservation='hmdp:seckill:v2:reservation:'..data.id
 redis.call('HSET',reservation,'state','reserved','voucherId',data.voucherId,'userId',data.userId,'orderId',data.id)
 redis.call('HSET','hmdp:seckill:v2:buyers:'..data.voucherId,data.userId,data.id)
 redis.call('XADD',KEYS[2],'*','id',data.id,'userId',data.userId,'voucherId',data.voucherId,'version','2')
 redis.call('XACK',KEYS[1],'g1',record[1])
end
return #records
