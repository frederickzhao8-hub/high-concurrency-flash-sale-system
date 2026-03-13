# Pacific High-Concurrency Caching & Seckill System

Pacific 是一个围绕高并发缓存、秒杀下单、分布式锁、异步削峰和多实例部署打造的 Spring Boot 项目，适合用于简历展示 Redis、Kafka、Lua、Redisson 和 Nginx 的实战能力。

## 项目亮点

### 1. 高并发秒杀链路
- Redis + Lua 在入口侧完成库存预扣减和一人一单校验，避免超卖和重复下单。
- Redisson 分布式锁在订单消费侧做兜底串行化，保障同一用户消息重复投递时仍然幂等。
- `tb_voucher_order` 增加 `(voucher_id, user_id)` 唯一索引，进一步从数据库层拦截重复订单。

### 2. 异步下单与削峰
- 默认使用 Redis Stream 作为异步订单队列，支持 Pending List 补偿消费。
- 新增 Kafka 模式，可通过 `PACIFIC_SECKILL_QUEUE_TYPE=kafka` 切换到 Kafka 异步下单。
- Kafka 模式下如果消息发送失败，会执行 Redis 回滚 Lua，释放预扣减库存并移除用户下单标记。

### 3. 登录鉴权与安全控制
- 登录验证码存入 Redis，实现多实例会话共享。
- 验证码改为一次性消费，登录成功或失败后不会被重复利用，避免验证码重放。
- 增加验证码发送限流、登录失败计数、手机号黑名单、 token 黑名单，支持退出登录后在多实例环境下立即失效。

### 4. 负载均衡与部署
- 提供 Nginx 反向代理配置 [deploy/nginx/pacific.conf](deploy/nginx/pacific.conf)，支持多实例负载均衡、限流和上游故障剔除。
- 图片上传目录改为可配置，默认落到 `data/nginx/html/pacific/imgs`，避免本地硬编码路径。

## 核心实现位置

- 秒杀下单服务：[VoucherOrderServiceImpl.java](src/main/java/com/pacific/service/impl/VoucherOrderServiceImpl.java)
- Kafka 消费者：[KafkaVoucherOrderConsumer.java](src/main/java/com/pacific/mq/KafkaVoucherOrderConsumer.java)
- 登录与黑名单控制：[UserServiceImpl.java](src/main/java/com/pacific/service/impl/UserServiceImpl.java)
- Token 刷新与失效校验：[RefreshTokenInterceptor.java](src/main/java/com/pacific/interceptor/RefreshTokenInterceptor.java)
- 项目启动类：[PacificApplication.java](src/main/java/com/pacific/PacificApplication.java)
- 秒杀 Lua 脚本：
  - [seckill.lua](src/main/resources/seckill.lua)
  - [seckill_kafka.lua](src/main/resources/seckill_kafka.lua)
  - [seckill_rollback.lua](src/main/resources/seckill_rollback.lua)

## 运行方式

### 1. 准备依赖
- MySQL 8.x
- Redis 6.x+
- Kafka 3.x，可选；如果不启用 Kafka，可以直接使用默认的 Redis Stream 模式

### 2. 初始化数据库
执行 [pacific.sql](pacific.sql)

### 3. 配置环境变量

常用环境变量如下：

```bash
export PACIFIC_DB_URL='jdbc:mysql://127.0.0.1:3306/pacific?useSSL=false&serverTimezone=UTC'
export PACIFIC_DB_USERNAME='root'
export PACIFIC_DB_PASSWORD='001020'
export PACIFIC_REDIS_HOST='127.0.0.1'
export PACIFIC_REDIS_PORT='6379'
export PACIFIC_REDIS_PASSWORD='001020'
export PACIFIC_SECKILL_QUEUE_TYPE='redis-stream'
```

如果要启用 Kafka：

```bash
export PACIFIC_SECKILL_QUEUE_TYPE='kafka'
export PACIFIC_KAFKA_BOOTSTRAP_SERVERS='127.0.0.1:9092'
export PACIFIC_KAFKA_TOPIC='voucher-orders'
export PACIFIC_KAFKA_GROUP='pacific-order-consumer'
```

如果要覆盖图片上传目录：

```bash
export JAVA_TOOL_OPTIONS='-Dpacific.image-upload-dir=/absolute/path/to/nginx/html/pacific/imgs'
```

### 4. 启动

```bash
mvn spring-boot:run
```

多实例部署时分别修改端口启动，例如：

```bash
mvn spring-boot:run -Dspring-boot.run.arguments=--server.port=8081
mvn spring-boot:run -Dspring-boot.run.arguments=--server.port=8082
mvn spring-boot:run -Dspring-boot.run.arguments=--server.port=8083
```

然后加载 [deploy/nginx/pacific.conf](deploy/nginx/pacific.conf) 即可验证负载均衡与限流效果。

## 简历映射

- `Nginx reverse proxy load balancing`
  - [pacific.conf](deploy/nginx/pacific.conf) 中的 `upstream`、`least_conn`、`limit_req`
- `Redis-based session sharing and blacklist control`
  - [UserServiceImpl.java](src/main/java/com/pacific/service/impl/UserServiceImpl.java)
  - [RefreshTokenInterceptor.java](src/main/java/com/pacific/interceptor/RefreshTokenInterceptor.java)
- `Kafka asynchronous order placement and coupon seckill`
  - [VoucherOrderServiceImpl.java](src/main/java/com/pacific/service/impl/VoucherOrderServiceImpl.java)
  - [KafkaVoucherOrderConsumer.java](src/main/java/com/pacific/mq/KafkaVoucherOrderConsumer.java)
- `Lua optimistic + distributed locking`
  - [seckill.lua](src/main/resources/seckill.lua)
  - [seckill_kafka.lua](src/main/resources/seckill_kafka.lua)
  - [VoucherOrderServiceImpl.java](src/main/java/com/pacific/service/impl/VoucherOrderServiceImpl.java)

## 补充说明

- 代码包名、启动类、配置前缀、SQL 文件名和 Nginx 配置名已经统一切换为 `Pacific` / `pacific`。
- 默认队列模式仍然是 Redis Stream，方便本地直接运行。
- 如果切到 Kafka 模式，建议至少启动两个应用实例配合 Nginx 压测，更容易把高并发场景讲清楚。
