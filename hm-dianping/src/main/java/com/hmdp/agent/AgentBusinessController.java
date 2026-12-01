package com.hmdp.agent;

import cn.hutool.core.util.StrUtil;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.hmdp.dto.Result;
import com.hmdp.entity.*;
import com.hmdp.service.*;

import jakarta.servlet.http.HttpServletRequest;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.*;

/** Thin business adapters: original Shop/Voucher controllers; yudao resource ownership checks. */
@RestController
@ConditionalOnProperty(name = "hmdp.agent.enabled", havingValue = "true")
@RequestMapping("/internal/agent")
public class AgentBusinessController {
    private final IShopService shops;
    private final IVoucherService vouchers;
    private final IVoucherOrderService orders;
    private final ISeckillVoucherService seckill;
    private final StringRedisTemplate redis;
    private final JdbcTemplate jdbc;

    public AgentBusinessController(
            IShopService shops,
            IVoucherService vouchers,
            IVoucherOrderService orders,
            ISeckillVoucherService seckill,
            StringRedisTemplate redis,
            JdbcTemplate jdbc) {
        this.shops = shops;
        this.vouchers = vouchers;
        this.orders = orders;
        this.seckill = seckill;
        this.redis = redis;
        this.jdbc = jdbc;
    }

    private long user(HttpServletRequest request) {
        return (Long) request.getAttribute(AgentInternalInterceptor.USER_ID);
    }

    private void validatePage(int page) {
        if (page < 1 || page > 10000)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid page");
    }

    @GetMapping("/shop/search")
    public Result search(
            @RequestParam(required = false) String name,
            @RequestParam(required = false) Integer typeId,
            @RequestParam(defaultValue = "1") int page) {
        validatePage(page);
        if (typeId != null) return shops.queryShopByType(typeId, page, null, null);
        Page<Shop> result =
                shops.query()
                        .like(StrUtil.isNotBlank(name), "name", name)
                        .page(new Page<>(page, 20));
        return Result.ok(result.getRecords(), result.getTotal());
    }

    @GetMapping("/shop/{id}")
    public Result shop(@PathVariable Long id) {
        return shops.queryById(id);
    }

    @GetMapping("/vouchers")
    public Result vouchers(@RequestParam Long shopId) {
        return vouchers.queryVoucherOfShop(shopId);
    }

    @GetMapping("/vouchers/{id}")
    public Result voucher(@PathVariable Long id) {
        Voucher voucher = vouchers.getById(id);
        return voucher == null ? Result.fail("优惠券不存在") : Result.ok(voucher);
    }

    @GetMapping("/orders")
    public Result orders(HttpServletRequest request, @RequestParam(defaultValue = "1") int page) {
        validatePage(page);
        Page<VoucherOrder> result =
                orders.query()
                        .eq("user_id", user(request))
                        .orderByDesc("id")
                        .page(new Page<>(page, 20));
        return Result.ok(result.getRecords(), result.getTotal());
    }

    @GetMapping("/orders/{id}")
    public Result order(HttpServletRequest request, @PathVariable Long id) {
        VoucherOrder order = orders.getById(id);
        if (order == null || !Objects.equals(order.getUserId(), user(request)))
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "订单不存在");
        return Result.ok(order);
    }

    @GetMapping({"/seckill/{voucherId}/status", "/seckill/{voucherId}/stock"})
    public Result status(HttpServletRequest request, @PathVariable Long voucherId) {
        SeckillVoucher campaign = seckill.getById(voucherId);
        if (campaign == null) return Result.fail("秒杀活动不存在");
        Map<String, Object> result = new LinkedHashMap<>();
        LocalDateTime now = LocalDateTime.now();
        boolean active =
                !now.isBefore(campaign.getBeginTime()) && !now.isAfter(campaign.getEndTime());
        result.put("voucherId", voucherId);
        result.put("beginTime", campaign.getBeginTime());
        result.put("endTime", campaign.getEndTime());
        result.put("active", active);
        String stock = redis.opsForValue().get("seckill:stock:" + voucherId);
        result.put("stock", stock);
        long actor = user(request);
        boolean reserved =
                redis.opsForHash()
                        .hasKey(
                                com.hmdp.order.SeckillOrderWorker.buyers(voucherId),
                                String.valueOf(actor));
        boolean purchased =
                Boolean.TRUE.equals(
                                redis.opsForSet()
                                        .isMember(
                                                "seckill:order:" + voucherId,
                                                String.valueOf(actor)))
                        || orders.query().eq("user_id", actor).eq("voucher_id", voucherId).count()
                                > 0;
        result.put("alreadyReserved", reserved);
        result.put("alreadyPurchased", purchased);
        result.put(
                "eligible",
                active && stock != null && Long.parseLong(stock) > 0 && !reserved && !purchased);
        return Result.ok(result);
    }

    @GetMapping({"/policy", "/policy/search"})
    public Result policy(@RequestParam(defaultValue = "") String query) {
        return Result.ok(
                jdbc.queryForList(
                        "SELECT id,title,content FROM tb_customer_policy WHERE status=1 AND (title"
                            + " LIKE ? OR content LIKE ?) ORDER BY id DESC LIMIT 20",
                        "%" + query + "%",
                        "%" + query + "%"));
    }

    @PostMapping("/feedback")
    public Result feedback(HttpServletRequest request, @RequestBody Map<String, String> body) {
        String content = body.get("content"), key = body.get("idempotencyKey");
        if (content == null
                || content.trim().isEmpty()
                || content.length() > 2000
                || key == null
                || key.isEmpty()
                || key.length() > 100)
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "content and idempotencyKey are required");
        long userId = user(request);
        jdbc.update(
                "INSERT INTO tb_customer_feedback(user_id,content,idempotency_key) VALUES(?,?,?) ON"
                        + " DUPLICATE KEY UPDATE id=id",
                userId,
                content,
                key);
        Map<String, Object> saved =
                jdbc.queryForMap(
                        "SELECT id,user_id AS userId,content,status,create_time AS createTime FROM"
                                + " tb_customer_feedback WHERE user_id=? AND idempotency_key=?",
                        userId,
                        key);
        if (!content.equals(saved.get("content")))
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT, "Idempotency key already used for different content");
        return Result.ok(saved);
    }
}
