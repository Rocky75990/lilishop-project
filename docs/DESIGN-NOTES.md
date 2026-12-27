# 设计说明与排查记录

## 一、设计取舍

1. **搜索走 SPI 插槽而非 if-else**：`GoodsSearchEngineRegistry` 构造注入 `List<GoodsSearchEngine>`，按 `engineName` 路由。新增引擎 = 加一个类 + 改配置，业务调用方（DelegatingGoodsSearchService）零改动。
2. **消息编排与通道分离**：`LiliMessageTemplate` 保留序列化、afterCommit、重试、本地补偿队列；`MessageTransport` 只管"写出去"。切换 Redis / RocketMQ 不影响任何发送方。
3. **事务一致性**：`publish()` 在 Spring 事务活动时注册 `afterCommit`，避免回滚产生脏消息。
4. **延时消息语义近似**：Redis 用 ZSet 到期时间（秒级精确保留）；RocketMQ 映射为内置 18 级延迟（1s~2h），超过 2h 落到最大级（已知限制）。
5. **可靠性与幂等**：发送端有界补偿队列（默认 2000 条，满了丢弃并计数告警）；RocketMQ 消费失败 `RECONSUME_LATER`（默认 16 次后进 DLQ），Redis 端自建重试/死信。
6. **索引数据质量**：重建时跳过失效 SKU（499 条入库 / 2031 条跳过）；Bulk 分批 200；上下架用消息驱动增量同步，避免全量重算。
7. **版本治理**：云 SDK 传递引入 ES 9.x 客户端与 8.19 服务端不兼容 → 根 pom `dependencyManagement` 钉 8.19.27；RocketMQ 客户端同样钉版，防止传递依赖漂移。
8. **聚合补全放在写入入口**：`GoodsIndexEnricher` 在 `indexGoods/indexBatch` 前统一补全，保证所有写入路径（重建、增量、单条）数据一致。

## 二、排查记录（面试可展开）

1. **ES 客户端 `compatible-with=9` 报错**：`mvn dependency:tree` 定位到云 SDK 传递引入 `elasticsearch-java 9.5.6`，运行时 9.x 类抢先加载；根 pom dependencyManagement 钉 8.19.27 后，核验 fat jar 只剩 `elasticsearch-java-8.19.27.jar` 与 `elasticsearch-rest-client-8.19.27.jar`。
2. **ES 8.19 客户端 API 变化**：RangeQuery 变为变体类型（number/date/term），用 `javap` 对照真实签名改为 `.number(n -> n.field("price").gte(fMin).lte(fMax))`。
3. **本机 ES 启动异常**：Windows 沙箱下命名管道/临时目录被拦截 → TEMP/TMP/ES_TMPDIR 重定向到工作区；堆内存自动设置过大（7.5G）→ `jvm.options.d/heap.options` 限制 1G。
4. **RocketMQ 首次消费延迟**：消费者先于 topic 创建注册订阅，需等心跳周期（~30s）后才消费到；验收时用轮询等待而不是固定 sleep。
5. **参数聚合为空**：种子库 `li_goods.params` 全为 `[]`（数据问题非代码问题）；补样例参数 JSON 后走 `parseIndexed` 补全并重新上架，聚合输出生效。
6. **SQL 内嵌 JSON 转义丢引号**：改为 SQL 文件 + `mysql < file.sql` 导入。
7. **上游单元测试**：全量 1563 个测试中 1 个缓存失效断言失败（上游既有行为，未改动上游逻辑，记录为已知问题）。

## 三、已知限制

- `suggest` 为轻量实现（IK 匹配商品名去重返回，非 completion suggester）
- RocketMQ 消费端使用 `DefaultMQPushConsumer`（5.x 已标废弃，仍可用；可迁移至 LitePull/Proxy）
- 本地部署 ES 未开启安全认证（`xpack.security.enabled=false`，仅限本机开发）
- 种子数据无商品参数，参数聚合需自行造数据验证（见排查记录 5）
