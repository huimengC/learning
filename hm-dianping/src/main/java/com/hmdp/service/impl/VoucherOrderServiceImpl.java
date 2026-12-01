package com.hmdp.service.impl;

import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.hmdp.dto.Result;
import com.hmdp.entity.SeckillVoucher;
import com.hmdp.entity.VoucherOrder;
import com.hmdp.mapper.VoucherOrderMapper;
import com.hmdp.order.SeckillOrderWorker;
import com.hmdp.service.ISeckillVoucherService;
import com.hmdp.service.IVoucherOrderService;
import com.hmdp.utils.RedisIdWorker;
import com.hmdp.utils.UserHolder;

import jakarta.annotation.Resource;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.ZoneId;
import java.util.Arrays;

/** Original hmdp Lua reservation + yudao commit-before-ACK consumer adapted to v2. */
@Service
public class VoucherOrderServiceImpl extends ServiceImpl<VoucherOrderMapper, VoucherOrder>
        implements IVoucherOrderService {
    @Resource private ISeckillVoucherService seckillVoucherService;
    @Resource private RedisIdWorker redisIdWorker;
    @Resource private StringRedisTemplate stringRedisTemplate;

    @Override
    public Result seckillVoucher(Long voucherId) {
        Long userId = UserHolder.getUser().getId();
        SeckillVoucher voucher = seckillVoucherService.getById(voucherId);
        if (voucher == null) return Result.fail("秒杀活动不存在");
        long orderId = redisIdWorker.nextId("order");
        String result =
                stringRedisTemplate.execute(
                        SeckillOrderWorker.script("reserve-v2.lua", String.class),
                        Arrays.asList(
                                "seckill:stock:" + voucherId,
                                SeckillOrderWorker.buyers(voucherId),
                                SeckillOrderWorker.reservation(orderId),
                                SeckillOrderWorker.STREAM,
                                "seckill:order:" + voucherId),
                        userId.toString(),
                        String.valueOf(orderId),
                        voucherId.toString(),
                        String.valueOf(
                                voucher.getBeginTime()
                                        .atZone(ZoneId.systemDefault())
                                        .toInstant()
                                        .toEpochMilli()),
                        String.valueOf(
                                voucher.getEndTime()
                                        .atZone(ZoneId.systemDefault())
                                        .toInstant()
                                        .toEpochMilli()));
        if (result.startsWith("ok:")) return Result.ok(Long.parseLong(result.substring(3)));
        if ("time".equals(result)) {
            return Result.fail("不在秒杀活动时间内");
        }
        if ("stock".equals(result)) {
            return Result.fail("库存不足");
        }
        return Result.fail("不能重复下单");
    }
}
