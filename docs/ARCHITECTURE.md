# 架构说明

## 1. 模块结构（编译期多模块 / 运行期单体）

| 模块 | 职责 |
| :--- | :--- |
| `framework` | 领域模型、业务服务、SPI 扩展（搜索/消息/文件存储）、缓存/安全/工具基础 |
| `buyer-api :8888` | 买家端 API（C 端） |
| `manager-api :8887` | 管理端 API（平台/商家）+ 消息消费者 + 定时任务 |
| `im-api :8885` | 即时通讯（WebSocket） |
| `plugins/lilishop-plugin-oss-cloud` | 对象存储 SPI 插件（MinIO / 阿里云 OSS / 华为 OBS / 腾讯 COS） |

三端启动类均为 `@SpringBootApplication(scanBasePackages = "cn.lili")`，共享 framework 全部 Bean，按端口与 Controller 区分角色（"编译期微服务、运行期单体"）。

## 2. 运行期拓扑

```
              ┌────────────┐   ┌──────────────┐   ┌─────────┐
              │ buyer-api  │   │ manager-api  │   │ im-api  │
              │   :8888    │   │    :8887     │   │  :8885  │
              └─────┬──────┘   └──────┬───────┘   └────┬────┘
                    └────────┬────────┴────────────────┘
                             │  framework（业务服务 + SPI）
        ┌──────────┬─────────┼──────────┬─────────────┐
        ▼          ▼         ▼          ▼             ▼
      MySQL      Redis   Elasticsearch  RocketMQ   对象存储
      :3307      :6379     :9200       :9876/10911
```

## 3. 核心链路（Week 2 / 2.5 的改造点）

### 3.1 商品搜索链路

1. `GET /buyer/goods/goods/search` → `GoodsBuyerController.searchGoods` → `DelegatingGoodsSearchService.searchGoodsByPage`
2. `DelegatingGoodsSearchService` 按 `lili.search.engine` 路由 → `GoodsSearchEngineRegistry` 选中实现（mysql 默认 / elasticsearch）
3. `ElasticsearchGoodsSearchEngine.searchGoodsByPage`：bool 查询
   - `must`: `authFlag=PASS` + `marketEnable=UPPER` + `multi_match(keyword, IK 分词)`
   - `filter`: 分类/品牌 term、价格区间 range、nested 参数 attrList
   - `sort`: 白名单字段（price/buyCount/grade/releaseTime），默认按相关度/销量
4. 返回 `Page<GoodsIndex>`；`GET /buyer/goods/goods/search/related` 走 `getSelector`：
   - 分类 terms 聚合、品牌 terms 聚合 + top_hits 取品牌名、nested 参数聚合

> 商品列表页 `/buyer/goods/goods` 按 v5 设计直查数据库（不走搜索引擎）；搜索页 `/search` 才是搜索引擎入口。

### 3.2 消息链路（事务提交后发送，afterCommit）

1. 业务方法发消息：`liliMessageTemplate.syncSend(topic + ":" + tag, payload)`
2. `LiliMessageTemplate.publish`：检测到 Spring 事务 → 注册 `TransactionSynchronization.afterCommit`，提交后发送（防回滚脏消息）
3. `doPublish` 序列化 `QueueMessage` → `MessageTransport.send(topic, json, dueEpochSeconds)`
   - `lili.message.provider=redis`（默认）→ `RedisStreamMessageTransport`：XADD Stream / ZADD 延时集合
   - `lili.message.provider=rocketmq` → `RocketMQMessageTransport`：`DefaultMQProducer.send`（延时 → 18 级延迟级别）
4. 失败重试（50ms/200ms 短退避）+ 本地有界补偿队列（每 5 秒补发）
5. 消费端二选一（`@ConditionalOnProperty` 互斥）：
   - redis：`RedisQueueConsumer`（XREADGROUP+XACK 消费者组、延时 ZSet 原子搬运、重试/死信）
   - rocketmq：`RocketMQMessageConsumer`（`DefaultMQPushConsumer` 订阅 8 个主题，失败 `RECONSUME_LATER`，默认 16 次后进 DLQ）
   - 两者都调用同一个 `MessageDispatcher.dispatch(QueueMessage)` → 各业务监听器

### 3.3 ES 索引与增量同步

- 审核通过 / 上架：`GoodsMarketAuditManager` 发 `GENERATOR_GOODS_INDEX` → `GoodsMessageListener` 消费 → `registry.syncIndex` → ES 文档写入
- 下架 / 删除：发 `STORE_GOODS_DELETE` / `DOWN` → 消费 → `syncDelete` → 文档删除
- 全量重建：`GoodsIndexRebuildRunner`（`--lili.search.elasticsearch.rebuild=true` 时启动）遍历 SKU → `buildGoodsIndex` → 补全（品牌名/参数）→ 每 200 条 Bulk
- 文档补全：`GoodsIndexEnricher` 统一在写入前补 brandName（品牌表映射）与 attrList（`GoodsSearchParamParser.parseIndexed`）

## 4. 配置入口

| 配置项 | 取值 | 说明 |
| :--- | :--- | :--- |
| `lili.search.engine` | `mysql`（默认）/ `elasticsearch` | 搜索实现切换 |
| `lili.search.elasticsearch.host/port/scheme/index` | 127.0.0.1 / 9200 / http / lili_goods_index | ES 连接 |
| `lili.search.elasticsearch.rebuild` | `true` / `false` | 启动时全量重建索引 |
| `lili.message.provider` | `redis`（默认）/ `rocketmq` | 消息通道切换 |
| `lili.message.rocketmq-name-server` | 127.0.0.1:9876 | RocketMQ 连接 |
| `lili.message.rocketmq-producer-group` / `consumer-group` | 默认值可改 | 生产/消费组 |
