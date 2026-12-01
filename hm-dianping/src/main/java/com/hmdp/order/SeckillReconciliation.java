package com.hmdp.order;

import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import java.util.*;

/** Read-only audit, adapted from yudao TradeOrderStatisticsServiceImpl aggregate reporting. */
@Slf4j
@Component
@EnableScheduling
public class SeckillReconciliation {
 private final JdbcTemplate jdbc; private final StringRedisTemplate redis; private final SeckillOrderPersistence persistence;
 public SeckillReconciliation(JdbcTemplate jdbc,StringRedisTemplate redis,SeckillOrderPersistence persistence){this.jdbc=jdbc;this.redis=redis;this.persistence=persistence;}
 @Scheduled(fixedDelayString="${hmdp.seckill.reconcile-interval-ms:60000}")
 public void audit(){
  try {
   for(Long id:jdbc.queryForList("SELECT voucher_id FROM tb_seckill_voucher WHERE end_time >= NOW()",Long.class)){
    Map<String,Object> result=snapshot(id);
    if(!Boolean.TRUE.equals(result.get("matches"))) log.warn("Seckill inventory observation: {}",result);
   }
  } catch(Exception e){ log.error("Seckill inventory audit failed",e); }
 }
 public Map<String,Object> snapshot(long voucherId){
  Integer databaseStock=jdbc.queryForObject("SELECT stock FROM tb_seckill_voucher WHERE voucher_id=?",Integer.class,voucherId);
  long pending=0;
  for(Object id:redis.opsForHash().values(SeckillOrderWorker.buyers(voucherId))){
   long orderId=Long.parseLong(id.toString());
   if("reserved".equals(redis.opsForHash().get(SeckillOrderWorker.reservation(orderId),"state")) && !persistence.exists(orderId))pending++;
  }
  String redisStock=redis.opsForValue().get("seckill:stock:"+voucherId);
  Map<String,Object> result=new LinkedHashMap<>();result.put("voucherId",voucherId);result.put("databaseStock",databaseStock);result.put("redisStock",redisStock);result.put("pendingReservations",pending);
  result.put("matches",redisStock!=null && Long.parseLong(redisStock)==databaseStock-pending);
  // Concurrent reservations/commits may straddle this observation; discrepancies are never auto-repaired.
  result.put("consistentSnapshot",false);return result;
 }
}
