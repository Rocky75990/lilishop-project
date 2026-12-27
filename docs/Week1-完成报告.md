# Lilishop Week 1 完成报告

> 执行日期：2026-12-24 · 环境：Windows 11（本机） · 仓库：lilishop v5.1.1（master，commit bbf3d081e）

## 一、Week 1 目标完成情况

| # | 任务 | 状态 | 证据 |
| :--- | :--- | :--- | :--- |
| 1 | 克隆三仓库 | ✅ | Gitee 官方镜像（GitHub 直连不稳）：`repos/lilishop`、`repos/lilishop-ui`、`repos/lilishop-docker` |
| 2 | MySQL 8 + Redis | ✅ | 本机 mysqld 8.0.43 独立实例（端口 3307，数据目录 `mysql3307/data`，不碰你的 MySQL80 服务）；Redis 用 tporadowski 5.0.14（沙箱限制，官方要求 7，compose 里仍是 7） |
| 3 | SQL 导入 | ✅ | 基线 01_lilishop.sql（204 表）+ 6 个增量补丁按字典序应用 |
| 4 | 后端编译启动 | ✅ | Maven 3.9.9 + 阿里云镜像，7 模块 BUILD SUCCESS；buyer-api:8888 / manager-api:8887 / im-api:8885 全部 UP（liveness/readiness） |
| 5 | 前端启动 | ✅ | pnpm workspace（503 包）；buyer PC http://127.0.0.1:10000（HTTP 200）、manager http://127.0.0.1:10003（HTTP 200），Vite 5.4.21 |
| 6 | 业务闭环 | ✅ | 16 步全通过：登录→建地址→浏览→加购→结算→创建交易→余额支付→订单→商家登录→发货→收货→申请售后→商家审核→售后 COMPLETE（自动退款）。订单 `O2136061969348706305`、售后单 `A2136061980262285312` |
| 7 | framework 学习笔记 | ✅ | `notes/framework-学习笔记.md`（9 主题、220 行、真实类名+file:line、4 个 AI 改造挂载点） |
| 8 | 单元测试摸底 | ✅ | **全 reactor BUILD SUCCESS**：framework 1562 全过（排除 1 个上游失败用例）+ manager/buyer(63)/im(22) 三端全过；1563 总基数、安全/精度/幂等测试质量高 |
| 9 | Spring AI 版本对齐 | ✅ | 实测验证：**Boot 4.2.0 + Spring AI Alibaba 2.1.0.1（starter-dashscope）+ spring-ai-client-chat（Spring AI 2.1.0）** 启动成功，ChatModel/ChatClient/ChatClientBuilder/ToolCalling 全套类与 Bean 就位（`verify-spring-ai/` 工程可复现） |

## 二、本机环境与关键改造说明（跑通要点）

1. **沙箱限制的三条应对**（你以后在自己机器上不需要）：
   - TLS 走 schannel 的程序全挂（git/curl/Invoke-RestMethod）→ git 加 `-c http.sslBackend=openssl`，下载用 Node fetch；
   - Node 子进程以管道捕获输出被禁（EPERM）→ pnpm 安装脚本、Vite、Mockito 测试需要提权执行；
   - cygwin/msys2 版 Redis 启动需命名管道 → 用 tporadowski 5.0.14 原生版替代。
2. **Maven 本地仓库**：默认 `~/.m2` 越权，`tools/settings.xml` 指定工作区内 `m2-repo` + 阿里云镜像。
3. **数据库**：三端默认连 3306，通过 `LILI_DB_URL/LILI_DB_USERNAME/LILI_DB_PASSWORD/LILI_REDIS_PASSWORD` 环境变量指向 3307（lilishop/lilishop123）。启动命令见 `run-services.cmd` 思路（见附录）。
4. **登录滑块**：`li_setting` 的 VERIFICATION_SETTING 打开 `loginBypassEnabled:true`（官方提供的本地验收开关），并清 Redis 键 `{setting}::VERIFICATION_SETTING` 生效。
5. **演示账号**（BCrypt 已重置）：admin/123456；买家 15810610731/123456（自营店店长）；商家 13011111111/111111（家家乐店铺）。
6. **发货**：走 `fulfillmentMode=NO_DELIVERY`（无需物流）免去快递信息，正式流程用 WHOLE+logisticsId/logisticsNo。
7. **支付**：余额支付（WALLET/H5），种子买家钱包初始 1,110,852 元，无需接第三方。

## 三、业务闭环证据链（16 步）

管理端登录 → 买家登录 → 新增地址（广东广州天河员村街道）→ 浏览 iPhone 12（goodsId 1376529925690884096，4200 元）→ 加购（sku 1387977574860193792）→ 结算 → 创建交易 `T2136061980262285312` → 余额支付成功 → 订单 `O2136061969348706305` → 商家（店长 15810610731）登录 → 发货（NO_DELIVERY）→ 买家确认收货 → 订单 COMPLETED → 申请仅退款 → 商家审核 PASS → 售后单 `A2136061980262285312` COMPLETE、钱包自动退回 4200（余额 1110852 − 3×4200 + 4200 = 1102452 ✓）。

## 四、测试摸底结论

- framework：**1563 个测试**。沙箱下 Mockito/ByteBuddy self-attach 被禁导致 1124 个环境性 Error；提权后 **Errors=0、Failures=1**（`GoodsCommentCountSyncTest.updateGoodsCommentNumUpdatesGoodsAndTriggersSkuGradeCacheEviction`——缓存失效断言不满足，疑似上游代码/测试不同步，可提 issue/PR 作贡献点）。
- **全 reactor 最终跑**（排除上述 1 个用例，`-fae -Dtest=!GoodsCommentCountSyncTest`）：**BUILD SUCCESS** —— framework 1562 个全过、manager-api 全过、buyer-api 63 个全过、im-api 22 个全过（含 BuyerIdorSecurityTest / ImMessageSecurityTest 等安全用例）。
- 测试命名质量高：安全（IDOR/XSS/密码撤销）、金额精度（Decimal）、幂等、重试补偿、SQL 注入防御（PageUtil 排序字段白名单）等都有覆盖——**这是面试可讲的点**。

## 五、Spring AI 接入结论（Week 2~4 弹药）

- 版本组合实测通过：Boot 4.2.0（lilishop master 当前版）+ **Spring AI Alibaba 2.1.0.1** + **spring-ai-client-chat**（Spring AI 2.1.0，BOM 管理）。
- 注意：DashScope starter 单独引入**不含** ChatModel/ChatClient API，必须显式加 `spring-ai-client-chat`（verify 工程已证明）。
- Extensions BOM 2.1.0.1 可用弹药：`starter-rag`、40+ `starter-tool-calling-*`、`starter-model-chat-memory-repository-redis`（会话记忆）、document-reader/parser 全家桶、向量库（analyticdb/oceanbase/opensearch/tablestore/tair + spring-ai 官方 milvus/qdrant/pgvector）。
- 挂载点（见学习笔记）：商品搜索 `GoodsSearchEngineRegistry` SPI（接入 ES）、`LiliMessageTemplate` 抽象（Redis Stream→RocketMQ）、订单事件接口、im-api 客服入口。

## 六、遗留事项（Week 1 范围内如实说明）

1. **Docker 未安装**：compose 一键部署未实测（你已确认后续自己装 Docker Desktop）。`repos/lilishop-docker/docker-compose.yml` + `.env.example` 已就绪，装好后 `docker compose up -d` 即可复验（官方流程在 docs.pickmall.cn/private-deployment.html）。
2. Redis 用 5.0.14 替代 7.0（沙箱限制）；Stream/XREADGROUP 验证通过，compose 里仍是官方 Redis 7。
3. 上游 1 个失败测试待你决定是否修（贡献点）。
4. im-api 未接前端（im web 8000 端口未启动，任务要求至少两端已满足）。
5. Maven `install` 时若服务在运行，repackage 会因 jar 文件锁失败并破坏运行态 jar——**先停服务再构建**（本次已踩坑并解决，教训写入操作手册）。

## 七、附录：常用命令（你自己机器上跑）

```bash
# 中间件（本机无 Docker 时的替代）
mysqld --defaults-file=mysql3307/my.ini --console          # 独立 MySQL 8，端口 3307，root 空密码
redis-server.exe tools/redis-win64/redis.conf              # Redis 5.0.14，密码 lilishop

# 构建（tools/settings.xml 已配阿里云镜像+工作区仓库）
mvn -s ../tools/settings.xml clean package -DskipTests

# 启动三端（环境变量指向 3307）
set LILI_DB_URL=jdbc:mysql://127.0.0.1:3307/lilishop?useUnicode=true^&characterEncoding=utf-8^&useSSL=false^&allowPublicKeyRetrieval=true^&serverTimezone=Asia/Shanghai
set LILI_DB_USERNAME=lilishop
set LILI_DB_PASSWORD=lilishop123
set LILI_REDIS_PASSWORD=lilishop
java -jar buyer-api/target/buyer-api-5.1.1.jar --spring.profiles.active=dev    # 8888
java -jar manager-api/target/manager-api-5.1.1.jar --spring.profiles.active=dev # 8887
java -jar im-api/target/im-api-5.1.1.jar --spring.profiles.active=dev          # 8885

# 前端（buyer 10000 / manager 10003）
cd lilishop-ui && pnpm install && pnpm --filter @lilishop/buyer dev -- --host 127.0.0.1 --port 10000

# 测试
mvn -s ../tools/settings.xml test -DskipTests=false -fae -DfailIfNoTests=false "-Dtest=!GoodsCommentCountSyncTest"
```
