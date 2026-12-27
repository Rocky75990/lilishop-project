# B2B2C 电商平台 Java 后端工程实践

> 基于开源电商系统 [lilishop v5.1.1](https://gitee.com/beijing_hongye_huicheng/lilishop)（Apache-2.0）的工程化实践仓库：
> **全栈部署与业务闭环验证 → Elasticsearch 检索接入 → 消息通道 SPI（Redis Stream / RocketMQ 双实现）。**

## 项目定位

这是一个「在真实开源基座上做深度改造」的 Java 后端作品集项目，重点不在 CRUD，而在**中间件可替换的工程设计**与**可验证的改造结果**。

- 上游来源：[beijing_hongye_huicheng/lilishop](https://gitee.com/beijing_hongye_huicheng/lilishop)（Apache-2.0）
- 本仓库内容：上游 v5.1.1 源码 + 我完成的 3 个阶段的部署/改造/验证 + 全部文档与脚本
- 面试官可先看：`docs/` 下三份完成报告 → 再看 `framework/.../search/spi/elasticsearch/` 与 `framework/.../message/transport/` 下的新增代码

## 我完成了什么

### ① 全栈部署与交易业务闭环（Week 1）
- 三端 API（buyer-api :8888 / manager-api :8887 / im-api :8885）+ MySQL + Redis + Vue3 前端完整部署
- 打通「登录 → 加购 → 下单 → 支付 → 发货 → 售后（退货退款）」全链路（16 步实测通过）
- 环境：Java 21 · Spring Boot 4.2 · MySQL 8 · Redis · Vue3

### ② Elasticsearch 商品检索接入（Week 2）
- 在搜索 SPI 扩展槽新增 `ElasticsearchGoodsSearchEngine`（IK 中文分词、bool 复合查询、nested 参数聚合、Bulk 批量写入、搜索联想词）
- 全量重建：499 条有效 SKU 入索引（过滤 2031 条失效 SKU，避免无效数据进索引）
- 消息驱动增量同步：商品上下架/审核 → 消息 → ES 文档删/建，替代全量重算
- 聚合补全：品牌名称（品牌表映射）、商品参数 attrList（nested 参数聚合实测输出）
- **切换方式：`--lili.search.engine=elasticsearch`，业务代码零改动**

### ③ 消息通道 SPI：Redis Stream ⇄ RocketMQ 一键切换（Week 2.5）
- 抽象 `MessageTransport` SPI + 两个实现：`RedisStreamMessageTransport`（默认，Stream/ZSet）、`RocketMQMessageTransport`
- 保留 `LiliMessageTemplate` 的事务提交后发送（afterCommit）、短退避重试、本地补偿队列语义，编排与通道彻底解耦
- 消费端新增 `RocketMQMessageConsumer`，复用同一个 `MessageDispatcher` 与全部业务监听器（8 个主题）
- 双通道端到端验收：下架删文档/上架建文档闭环，RocketMQ 消费组 Diff=0（零积压）
- **切换方式：`--lili.message.provider=rocketmq`**

### ④ 工程与验证
- 全量 1563 个单元测试执行，定位 1 个上游断言失败用例
- 传递依赖版本治理：云 SDK 传递引入 ES 9.x 客户端（compatible-with=9 被 8.19 服务端拒绝）→ 根 pom `dependencyManagement` 钉版
- 验收脚本：`scripts/incr-sync-test.js`
- 文档：三份完成报告 + 架构说明 + 设计/排查记录

## 技术栈

| 层 | 技术 |
| :--- | :--- |
| 语言/框架 | Java 21 · Spring Boot 4.2 · MyBatis-Plus 3.5 · Spring Security/JWT |
| 存储/中间件 | MySQL 8 · Redis（Redisson/Stream）· Elasticsearch 8.19 + IK · RocketMQ 5.3 · MinIO/OSS（SPI） |
| 前端 | Vue3 + uni-app（买家 PC/移动端、管理后台） |
| 工程 | Maven 多模块 · Docker Compose · JUnit/Mockito · OpenAPI |

## 架构

```
              ┌────────────┐   ┌──────────────┐   ┌─────────┐
              │ buyer-api  │   │ manager-api  │   │ im-api  │
              │   :8888    │   │    :8887     │   │  :8885  │
              └─────┬──────┘   └──────┬───────┘   └────┬────┘
                    └────────┬────────┴────────────────┘
                             │  framework（业务 + SPI：search / message / file）
        ┌──────────┬─────────┼──────────┬─────────────┐
        ▼          ▼         ▼          ▼             ▼
      MySQL      Redis   Elasticsearch  RocketMQ   对象存储
      :3307      :6379     :9200       :9876/10911
```

- 编译期多模块、运行期单体：三端 API 共享 framework 的全部 Bean，按端口/Controller 区分角色
- 详细链路（搜索请求、消息 afterCommit 流、索引增量同步）见 [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md)

## 快速开始

```bash
# 1) 中间件（Docker）
docker compose -f deploy/docker-compose.yml up -d      # MySQL + Redis + ES(+IK) + RocketMQ

# 2) 数据库：建表结构（本仓库 DB/schema.sql）+ 初始化数据
#    完整初始化数据可使用上游仓库 DB/lilishop.sql（约 71MB，未随本仓库提交）

# 3) 启动三端（dev 配置示例）
java -jar buyer-api/target/buyer-api-5.1.1.jar   --spring.profiles.active=dev \
     --lili.search.engine=elasticsearch --lili.search.elasticsearch.rebuild=true
java -jar manager-api/target/manager-api-5.1.1.jar --spring.profiles.active=dev \
     --lili.search.engine=elasticsearch --lili.message.provider=rocketmq
java -jar im-api/target/im-api-5.1.1.jar --spring.profiles.active=dev

# 4) 验收
curl --get "http://127.0.0.1:8888/buyer/goods/goods/search" --data-urlencode "keyword=手机"
node scripts/incr-sync-test.js     # 上下架 → ES 增量同步闭环
```

> 说明：`DB/schema.sql` 为纯表结构（379KB）；数据文件、构建产物（target/）、ES/IK/RocketMQ 二进制均不在仓库内。

## 目录

```
framework/src/main/java/cn/lili/modules/search/spi/elasticsearch/   # ES 引擎/客户端/重建/补全
framework/src/main/java/cn/lili/message/                           # MessageTransport SPI + 双实现
manager-api/src/main/java/cn/lili/message/RocketMQMessageConsumer.java
deploy/                                                            # Docker Compose + RocketMQ Broker 配置
docs/                                                              # 三份完成报告 + 架构 + 设计记录
scripts/                                                           # 验收脚本
DB/schema.sql                                                      # 表结构（纯结构）
```

## 文档索引

| 文档 | 内容 |
| :--- | :--- |
| [docs/Week1-完成报告.md](docs/Week1-完成报告.md) | 全栈部署与交易闭环验证 |
| [docs/Week2-完成报告.md](docs/Week2-完成报告.md) | Elasticsearch 检索接入（索引/分词/增量/聚合） |
| [docs/Week2.5-完成报告.md](docs/Week2.5-完成报告.md) | 消息通道 SPI（Redis Stream / RocketMQ） |
| [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) | 模块结构、核心链路与配置入口 |
| [docs/DESIGN-NOTES.md](docs/DESIGN-NOTES.md) | 设计取舍、排查记录、已知限制 |

## 声明

- 上游项目：[beijing_hongye_huicheng/lilishop](https://gitee.com/beijing_hongye_huicheng/lilishop)，Apache-2.0，保留 LICENSE/NOTICE
- 本仓库为学习与求职作品集用途的 fork 与改造（整理后统一提交，开发过程见 `docs/` 三份完成报告）；改造源码见 `framework/src/main/java/cn/lili/modules/search/spi/elasticsearch/` 与 `framework/src/main/java/cn/lili/message/transport/`
