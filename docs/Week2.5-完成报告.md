# Lilishop Week 2.5（方案 B）完成报告：消息通道 RocketMQ 切换 + ES 聚合收尾

> 完成日期：2026-12-27 · 基于 lilishop v5.1.1 本机 fork · RocketMQ 5.3.2（NameServer 9876 + Broker 10911，本机 zip 部署）

## 一、目标完成情况

| # | 任务 | 状态 | 证据 |
| :--- | :--- | :--- | :--- |
| 1 | 消息通道 SPI 抽象 | ✅ | `MessageTransport` 接口 + `RedisStreamMessageTransport`（默认）+ `RocketMQMessageTransport`，配置 `lili.message.provider=redis\|rocketmq` 切换，发送方零改动 |
| 2 | RocketMQ 部署 | ✅ | 5.3.2 单节点：clusterList 显示 DefaultCluster/lilishop-broker V5_3_2 ACTIVATED |
| 3 | RocketMQ 生产/消费 | ✅ | Producer 按 topic 发送（延时秒数→RocketMQ 18 级延迟映射）；`RocketMQMessageConsumer` 订阅 8 主题，复用 `MessageDispatcher` 与全部业务监听器 |
| 4 | 事务提交后发送语义保留 | ✅ | `afterCommit`/重试/本地补偿队列由 `LiliMessageTemplate` 统一编排，与通道无关 |
| 5 | 端到端验收（两通道） | ✅ | redis 模式：下架删/上架建 ES 文档闭环 ✓；rocketmq 模式：同一闭环 ✓，消费组进度 Diff=0 零积压 |
| 6 | ES 品牌名补全 | ✅ | 聚合显示真实品牌名（威斯汀/美团/beats/佳能…） |
| 7 | ES 参数聚合补全 | ✅ | `GoodsIndexEnricher`（复用 `GoodsSearchParamParser.parseIndexed`）+ 实测 paramOptions：`[{"key":"屏幕尺寸","values":["6.53英寸"]},{"key":"运行内存","values":["8GB"]}]` |
| 8 | suggest 轻量实现 | ✅ | 按关键词 IK 匹配商品名去重返回（`ElasticsearchGoodsSearchEngine.suggest`） |
| 9 | Docker Compose | ✅ | ES 之外新增 rocketmq-namesrv + rocketmq-broker 服务（配置/数据卷/端口，含单机网络注意事项注释） |

## 二、改造清单

**新增**：
- framework：`message/MessageTransport.java`、`message/transport/RedisStreamMessageTransport.java`、`message/transport/RocketMQMessageTransport.java`、`common/properties/MessageProviderProperties.java`、`message/config/MessageProviderConfig.java`、`search/spi/elasticsearch/GoodsIndexEnricher.java`
- manager-api：`message/RocketMQMessageConsumer.java`

**修改**：
- `LiliMessageTemplate`：新增双构造器（默认 Redis 通道兼容测试），`writeToRedis` 委托 `MessageTransport.send`——**编排逻辑（afterCommit/重试/补偿）与通道实现彻底解耦**
- `RedisQueueConsumer`：增加 `provider=redis` 条件（rocketmq 模式不双跑）
- `ElasticsearchGoodsSearchEngine`：indexGoods/indexBatch 写入前经 `GoodsIndexEnricher` 补全 brandName/attrList；新增 suggest 实现
- pom：`rocketmq-client 5.3.2`（dependencyManagement 钉版）
- docker：compose + `config/rocketmq-broker.conf`

## 三、面试话术（简历条目已并入 简历-项目描述与面试口径.md）

> - 将消息队列抽象为可切换通道：定义 MessageTransport SPI（Redis Stream / RocketMQ 双实现），保留事务提交后发送、失败重试与本地补偿语义，通过配置一键切换且业务代码零改动；
> - 完成 Elasticsearch 检索聚合收尾：品牌名称补全、商品参数索引与 nested 聚合（实测参数筛选生效）、搜索联想词。

## 四、踩坑记录

1. **RocketMQ topic 首次消费延迟**：消费者先于 topic 创建注册订阅，心跳周期（~30s）内消息积压不消费——测试时需长轮询等待；生产上建议提前建好 topic 或预热。
2. **Windows 启动**：mqnamesrv/mqbroker 需要 ROCKETMQ_HOME 环境变量；broker 存储目录通过 broker.conf 指定（本机指向工作区）。
3. **种子数据无商品参数**（params 均为空数组）：参数聚合为空是数据问题而非代码问题；通过给示例商品补真实参数 JSON 完成端到端验证。
4. SQL 内嵌 JSON 转义易丢引号 → 改为 SQL 文件 + `<` 重定向导入，规避转义坑。

## 五、验收命令速查

```bash
# 切换 RocketMQ 通道（buyer/manager 加该 flag；重启后生效）
java -jar manager-api/target/manager-api-5.1.1.jar --spring.profiles.active=dev --lili.message.provider=rocketmq

# RocketMQ 状态
bin\mqadmin.cmd clusterList -n 127.0.0.1:9876
bin\mqadmin.cmd consumerProgress -g lili_consumer_group -n 127.0.0.1:9876

# 闭环回归
node lilishop-week1/incr-sync-test.js
```

## 六、已知限制（诚实标注）

- RocketMQ 消费端使用 DefaultMQPushConsumer（5.x 标注废弃但仍可用，6.x 前可平滑迁移至 LitePull/Proxy 模式）；
- 延时消息在 RocketMQ 侧映射为内置 18 级延迟（最大 2 小时），超出部分取最大级；
- RocketMQ 消息 Tag 统一为 `*` 过滤，业务分发仍由 MessageDispatcher 按 QueueMessage.tags 路由（与 Redis 通道一致）；
- Docker 桥接网络下宿主机访问 broker 需调整 brokerIP1 或 host 网络（compose 注释已注明）。
