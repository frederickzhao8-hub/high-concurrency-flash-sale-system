package com.pacific.mq;

import com.pacific.entity.VoucherOrder;
import com.pacific.service.IVoucherOrderService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

import javax.annotation.Resource;

@Slf4j
@Component
@ConditionalOnProperty(name = "pacific.seckill.queue.type", havingValue = "kafka")
public class KafkaVoucherOrderConsumer {
    @Resource
    private IVoucherOrderService voucherOrderService;

    @KafkaListener(
            topics = "${pacific.seckill.queue.kafka.topic:voucher-orders}",
            groupId = "${pacific.seckill.queue.kafka.group:pacific-order-consumer}"
    )
    public void consume(VoucherOrder voucherOrder) {
        log.debug("consume voucher order from kafka, orderId={}", voucherOrder.getId());
        voucherOrderService.consumeVoucherOrder(voucherOrder);
    }
}
