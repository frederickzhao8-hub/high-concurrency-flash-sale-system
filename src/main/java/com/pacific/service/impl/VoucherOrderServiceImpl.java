package com.pacific.service.impl;

import cn.hutool.core.bean.BeanUtil;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.pacific.dto.Result;
import com.pacific.dto.UserDTO;
import com.pacific.entity.SeckillVoucher;
import com.pacific.entity.VoucherOrder;
import com.pacific.mapper.VoucherOrderMapper;
import com.pacific.service.ISeckillVoucherService;
import com.pacific.service.IVoucherOrderService;
import com.pacific.utils.RedisIdWorker;
import com.pacific.utils.UserHolder;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Lazy;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.connection.stream.Consumer;
import org.springframework.data.redis.connection.stream.MapRecord;
import org.springframework.data.redis.connection.stream.ReadOffset;
import org.springframework.data.redis.connection.stream.StreamOffset;
import org.springframework.data.redis.connection.stream.StreamReadOptions;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.annotation.PostConstruct;
import javax.annotation.Resource;
import java.lang.management.ManagementFactory;
import java.time.Duration;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

@Service
@Slf4j
public class VoucherOrderServiceImpl extends ServiceImpl<VoucherOrderMapper, VoucherOrder> implements IVoucherOrderService {
    private static final ExecutorService SECKILL_ORDER_EXECUTOR = Executors.newSingleThreadExecutor();
    private static final DefaultRedisScript<Long> SECKILL_STREAM_SCRIPT;
    private static final DefaultRedisScript<Long> SECKILL_KAFKA_SCRIPT;
    private static final DefaultRedisScript<Long> SECKILL_ROLLBACK_SCRIPT;

    static {
        SECKILL_STREAM_SCRIPT = new DefaultRedisScript<>();
        SECKILL_STREAM_SCRIPT.setLocation(new ClassPathResource("seckill.lua"));
        SECKILL_STREAM_SCRIPT.setResultType(Long.class);

        SECKILL_KAFKA_SCRIPT = new DefaultRedisScript<>();
        SECKILL_KAFKA_SCRIPT.setLocation(new ClassPathResource("seckill_kafka.lua"));
        SECKILL_KAFKA_SCRIPT.setResultType(Long.class);

        SECKILL_ROLLBACK_SCRIPT = new DefaultRedisScript<>();
        SECKILL_ROLLBACK_SCRIPT.setLocation(new ClassPathResource("seckill_rollback.lua"));
        SECKILL_ROLLBACK_SCRIPT.setResultType(Long.class);
    }

    @Resource
    private ISeckillVoucherService seckillVoucherService;
    @Resource
    private RedisIdWorker redisIdWorker;
    @Resource
    private RedissonClient redissonClient;
    @Resource
    private StringRedisTemplate stringRedisTemplate;
    @Resource
    @Lazy
    private IVoucherOrderService voucherOrderService;
    @Resource
    private KafkaTemplate<String, VoucherOrder> kafkaTemplate;

    @Value("${pacific.seckill.queue.type:redis-stream}")
    private String queueType;
    @Value("${pacific.seckill.queue.stream.name:stream.orders}")
    private String streamName;
    @Value("${pacific.seckill.queue.stream.group:g1}")
    private String streamGroup;
    @Value("${pacific.seckill.queue.kafka.topic:voucher-orders}")
    private String kafkaTopic;

    private String streamConsumerName;

    @PostConstruct
    private void init() {
        streamConsumerName = "c-" + ManagementFactory.getRuntimeMXBean().getName().replace('@', '-');
        if (!isRedisStreamMode()) {
            return;
        }
        ensureStreamGroup();
        SECKILL_ORDER_EXECUTOR.submit(() -> {
            while (true) {
                try {
                    List<MapRecord<String, Object, Object>> records = stringRedisTemplate.opsForStream().read(
                            Consumer.from(streamGroup, streamConsumerName),
                            StreamReadOptions.empty().count(1).block(Duration.ofSeconds(2)),
                            StreamOffset.create(streamName, ReadOffset.lastConsumed())
                    );
                    if (records == null || records.isEmpty()) {
                        continue;
                    }
                    handleStreamRecord(records.get(0));
                } catch (Exception e) {
                    log.error("redis stream order consumer failed", e);
                    handlePendingList();
                }
            }
        });
    }

    @Override
    public Result seckillVoucher(Long voucherId) {
        UserDTO user = UserHolder.getUser();
        Long orderId = redisIdWorker.nextId("order");
        Long result = isKafkaMode()
                ? stringRedisTemplate.execute(
                SECKILL_KAFKA_SCRIPT,
                Collections.emptyList(),
                voucherId.toString(),
                user.getId().toString()
        )
                : stringRedisTemplate.execute(
                SECKILL_STREAM_SCRIPT,
                Collections.emptyList(),
                voucherId.toString(),
                user.getId().toString(),
                orderId.toString()
        );
        if (result == null) {
            return Result.fail("下单失败，请稍后重试");
        }
        int code = result.intValue();
        if (code != 0) {
            return Result.fail(code == 1 ? "库存不足" : "禁止重复下单");
        }
        if (isKafkaMode()) {
            VoucherOrder voucherOrder = new VoucherOrder();
            voucherOrder.setId(orderId);
            voucherOrder.setUserId(user.getId());
            voucherOrder.setVoucherId(voucherId);
            try {
                kafkaTemplate.send(kafkaTopic, orderId.toString(), voucherOrder).get();
            } catch (Exception e) {
                rollbackReservation(voucherId, user.getId());
                log.error("send seckill order message to kafka failed, orderId={}", orderId, e);
                return Result.fail("下单失败，请稍后重试");
            }
        }
        return Result.ok(orderId);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Result getResult(Long voucherId) {
        VoucherOrder voucherOrder = new VoucherOrder();
        voucherOrder.setId(redisIdWorker.nextId("order"));
        voucherOrder.setVoucherId(voucherId);
        voucherOrder.setUserId(UserHolder.getUser().getId());
        createVoucherOrder(voucherOrder);
        return Result.ok(voucherOrder.getId());
    }

    @Override
    public void consumeVoucherOrder(VoucherOrder voucherOrder) {
        Long userId = voucherOrder.getUserId();
        RLock lock = redissonClient.getLock("lock:order:" + userId);
        boolean isLock = lock.tryLock();
        if (!isLock) {
            throw new IllegalStateException("duplicate voucher order task");
        }
        try {
            voucherOrderService.createVoucherOrder(voucherOrder);
        } finally {
            lock.unlock();
        }
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void createVoucherOrder(VoucherOrder voucherOrder) {
        Long count = lambdaQuery()
                .eq(VoucherOrder::getVoucherId, voucherOrder.getVoucherId())
                .eq(VoucherOrder::getUserId, voucherOrder.getUserId())
                .count();
        if (count != null && count > 0) {
            log.info("skip duplicate voucher order, userId={}, voucherId={}", voucherOrder.getUserId(), voucherOrder.getVoucherId());
            return;
        }
        boolean success = seckillVoucherService.update(
                new LambdaUpdateWrapper<SeckillVoucher>()
                        .eq(SeckillVoucher::getVoucherId, voucherOrder.getVoucherId())
                        .gt(SeckillVoucher::getStock, 0)
                        .setSql("stock=stock-1")
        );
        if (!success) {
            throw new IllegalStateException("voucher stock not enough");
        }
        save(voucherOrder);
    }

    private void handlePendingList() {
        while (true) {
            try {
                List<MapRecord<String, Object, Object>> records = stringRedisTemplate.opsForStream().read(
                        Consumer.from(streamGroup, streamConsumerName),
                        StreamReadOptions.empty().count(1),
                        StreamOffset.create(streamName, ReadOffset.from("0"))
                );
                if (records == null || records.isEmpty()) {
                    break;
                }
                handleStreamRecord(records.get(0));
            } catch (Exception e) {
                log.error("handle redis stream pending list failed", e);
                try {
                    Thread.sleep(100L);
                } catch (InterruptedException interruptedException) {
                    Thread.currentThread().interrupt();
                    return;
                }
            }
        }
    }

    private void handleStreamRecord(MapRecord<String, Object, Object> record) {
        Map<Object, Object> values = record.getValue();
        VoucherOrder voucherOrder = BeanUtil.fillBeanWithMap(values, new VoucherOrder(), true);
        voucherOrderService.consumeVoucherOrder(voucherOrder);
        stringRedisTemplate.opsForStream().acknowledge(streamName, streamGroup, record.getId());
    }

    private void ensureStreamGroup() {
        try {
            if (!Boolean.TRUE.equals(stringRedisTemplate.hasKey(streamName))) {
                stringRedisTemplate.opsForStream().add(streamName, Collections.singletonMap("bootstrap", "0"));
            }
            stringRedisTemplate.opsForStream().createGroup(streamName, ReadOffset.latest(), streamGroup);
        } catch (Exception e) {
            String message = e.getMessage();
            if (message == null || !message.contains("BUSYGROUP")) {
                throw e;
            }
        }
    }

    private void rollbackReservation(Long voucherId, Long userId) {
        stringRedisTemplate.execute(
                SECKILL_ROLLBACK_SCRIPT,
                Collections.emptyList(),
                voucherId.toString(),
                userId.toString()
        );
    }

    private boolean isKafkaMode() {
        return "kafka".equalsIgnoreCase(queueType);
    }

    private boolean isRedisStreamMode() {
        return !isKafkaMode();
    }
}
