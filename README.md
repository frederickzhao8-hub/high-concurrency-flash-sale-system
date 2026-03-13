# Pacific

Pacific is a Spring Boot service for flash sale order processing with Redis-based stock control, asynchronous order dispatch, distributed locking, and basic web UI support for local verification.

## Overview

The service is designed around a high-concurrency seckill workflow:

- Redis and Lua are used at the request entry point for atomic stock reservation and duplicate-order checks.
- Orders are processed asynchronously through Redis Stream by default, with optional Kafka support.
- Redisson distributed locks and a database unique index are used to guarantee idempotency on the consumer side.
- Redis is also used for login verification codes, session sharing, blacklist control, and token invalidation.

## Architecture

Main request path:

1. Client submits a seckill request.
2. Redis Lua script validates stock and one-user-one-order constraints.
3. The request is forwarded to an asynchronous queue.
   - `redis-stream` is the default mode.
   - `kafka` can be enabled through configuration.
4. The consumer creates the order in MySQL.
5. Redisson lock plus database unique index provide duplicate-order protection.

Failure handling:

- In Kafka mode, if message delivery fails after Redis reservation succeeds, a rollback Lua script restores the reserved stock and clears the user-order marker.

## Technology Stack

- Java
- Spring Boot
- MyBatis-Plus
- MySQL
- Redis
- Lua
- Redisson
- Kafka
- Nginx
- Maven

## Repository Layout

```text
.
├── deploy/nginx/                  Nginx configuration
├── src/main/java/com/pacific/     Application source code
├── src/main/resources/            Spring configuration, mappers, Lua scripts
├── src/main/resources/static/     Built-in demo UI
├── pacific.sql                    Database schema and seed data
└── pom.xml                        Maven project definition
```

## Core Components

- Application entry: [src/main/java/com/pacific/PacificApplication.java](src/main/java/com/pacific/PacificApplication.java)
- Order workflow: [src/main/java/com/pacific/service/impl/VoucherOrderServiceImpl.java](src/main/java/com/pacific/service/impl/VoucherOrderServiceImpl.java)
- Kafka consumer: [src/main/java/com/pacific/mq/KafkaVoucherOrderConsumer.java](src/main/java/com/pacific/mq/KafkaVoucherOrderConsumer.java)
- Login service: [src/main/java/com/pacific/service/impl/UserServiceImpl.java](src/main/java/com/pacific/service/impl/UserServiceImpl.java)
- Token refresh interceptor: [src/main/java/com/pacific/interceptor/RefreshTokenInterceptor.java](src/main/java/com/pacific/interceptor/RefreshTokenInterceptor.java)
- Redis Stream / Kafka queue config: [src/main/resources/application.yaml](src/main/resources/application.yaml)
- Lua scripts:
  - [src/main/resources/seckill.lua](src/main/resources/seckill.lua)
  - [src/main/resources/seckill_kafka.lua](src/main/resources/seckill_kafka.lua)
  - [src/main/resources/seckill_rollback.lua](src/main/resources/seckill_rollback.lua)

## Requirements

- Java 8 or later
- Maven 3.8 or later
- MySQL 8.x
- Redis 6.x or later
- Kafka 3.x if Kafka mode is enabled

## Configuration

The application uses environment variables for infrastructure configuration.

### Required for local development

```bash
export PACIFIC_DB_URL='jdbc:mysql://127.0.0.1:3306/pacific?useSSL=false&serverTimezone=UTC'
export PACIFIC_DB_USERNAME='root'
export PACIFIC_DB_PASSWORD='001020'
export PACIFIC_REDIS_HOST='127.0.0.1'
export PACIFIC_REDIS_PORT='6379'
export PACIFIC_REDIS_PASSWORD='001020'
export PACIFIC_SECKILL_QUEUE_TYPE='redis-stream'
```

### Kafka mode

```bash
export PACIFIC_SECKILL_QUEUE_TYPE='kafka'
export PACIFIC_KAFKA_BOOTSTRAP_SERVERS='127.0.0.1:9092'
export PACIFIC_KAFKA_TOPIC='voucher-orders'
export PACIFIC_KAFKA_GROUP='pacific-order-consumer'
```

### Optional

```bash
export JAVA_TOOL_OPTIONS='-Dpacific.image-upload-dir=/absolute/path/to/nginx/html/pacific/imgs'
```

## Database Initialization

Create the target database and run:

```bash
mysql -uroot pacific < pacific.sql
```

## Build

```bash
mvn -q -DskipTests compile
```

## Run

```bash
mvn spring-boot:run
```

Default local address:

```text
http://127.0.0.1:8081/
```

## Built-in Demo UI

The repository includes a lightweight static UI served by Spring Boot. It can be used to:

- send login verification codes
- paste or save authorization tokens
- browse shops and vouchers
- trigger seckill requests
- inspect recent request results

This UI is intended for local verification only and is not a production frontend.

## Multi-instance Setup

Example local multi-instance startup:

```bash
mvn spring-boot:run -Dspring-boot.run.arguments=--server.port=8081
mvn spring-boot:run -Dspring-boot.run.arguments=--server.port=8082
mvn spring-boot:run -Dspring-boot.run.arguments=--server.port=8083
```

You can then use [deploy/nginx/pacific.conf](deploy/nginx/pacific.conf) to place Nginx in front of the instances.

## Operational Notes

- The default queue mode is `redis-stream`.
- Kafka mode is optional and is intended for queue decoupling and failure-compensation scenarios.
- Order idempotency is enforced at both the application and database layers.
- The project naming has been standardized to `Pacific` / `pacific` across package names, application names, SQL files, and Nginx configuration.
