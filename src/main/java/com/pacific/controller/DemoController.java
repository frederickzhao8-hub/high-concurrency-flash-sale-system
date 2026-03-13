package com.pacific.controller;

import com.pacific.dto.Result;
import com.pacific.service.ISeckillVoucherService;
import com.pacific.service.IShopService;
import com.pacific.service.IShopTypeService;
import com.pacific.service.IVoucherService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import javax.annotation.Resource;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/demo")
public class DemoController {

    @Value("${spring.application.name:pacific}")
    private String appName;

    @Value("${server.port:8081}")
    private String serverPort;

    @Value("${pacific.seckill.queue.type:redis-stream}")
    private String queueMode;

    @Resource
    private IShopService shopService;

    @Resource
    private IShopTypeService shopTypeService;

    @Resource
    private IVoucherService voucherService;

    @Resource
    private ISeckillVoucherService seckillVoucherService;

    @GetMapping("/overview")
    public Result overview() {
        Map<String, Object> counts = new LinkedHashMap<>();
        counts.put("shops", shopService.count());
        counts.put("shopTypes", shopTypeService.count());
        counts.put("vouchers", voucherService.count());
        counts.put("seckillVouchers", seckillVoucherService.count());

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("appName", appName);
        data.put("serverPort", serverPort);
        data.put("queueMode", queueMode);
        data.put("counts", counts);
        data.put("architectureFlow", List.of(
                "Nginx reverse proxy receives traffic and distributes requests to backend instances.",
                "Redis + Lua checks stock and user eligibility before the order enters the hot path.",
                "Redis Stream or Kafka absorbs burst traffic and smooths peak write pressure.",
                "Worker thread uses distributed lock + DB unique index to finish idempotent order creation.",
                "MySQL persists the final order while Redis keeps session, code, stock and blacklist state."
        ));
        data.put("resumeHighlights", List.of(
                Map.of(
                        "title", "Nginx Reverse Proxy Load Balancing",
                        "detail", "Traffic enters through Nginx first, which helps distribute requests and shield backend nodes from direct bursts."
                ),
                Map.of(
                        "title", "Redis-based SMS Login and Session Sharing",
                        "detail", "验证码、登录态、黑名单都在 Redis 中共享，适合多实例部署和退出后即时失效。"
                ),
                Map.of(
                        "title", "Async Order Placement with Queue Decoupling",
                        "detail", "秒杀请求先过 Redis/Lua，再通过 Redis Stream 或 Kafka 异步削峰，避免把热点直接压到数据库。"
                ),
                Map.of(
                        "title", "Lua + Distributed Locking for Order Safety",
                        "detail", "一人一单、库存预扣减、消费端分布式锁与数据库唯一索引共同保证不超卖和幂等。"
                )
        ));
        data.put("demoChecklist", List.of(
                "1. 粘贴 token 或验证码登录，验证 Redis 会话共享。",
                "2. 选择一个店铺，查看店铺券和秒杀券详情。",
                "3. 对演示秒杀券点击一次，返回订单号，证明异步下单链路可用。",
                "4. 对同一张秒杀券再次点击，返回“禁止重复下单”，证明一人一单。",
                "5. 点击退出登录后再试受保护接口，验证 token 失效。"
        ));
        return Result.ok(data);
    }
}
