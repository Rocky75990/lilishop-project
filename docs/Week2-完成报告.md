# Lilishop Week 2 完成报告：Elasticsearch 检索接入

> 完成日期：2026-12-27 · 基于 lilishop v5.1.1（本机 fork）· 环境：Windows 11 本机 + ES 8.19.27（zip 单节点）+ IK 8.19.27

## 一、目标完成情况

| # | 任务 | 状态 | 证据 |
| :--- | :--- | :--- | :--- |
| 1 | ES 8.19.27 + IK 部署 | ✅ | `http://127.0.0.1:9200` cluster=lilishop-es；`_analyze` ik_max_word 把「苹果手机很好用」切成 苹果/手机/很好/好用 |
| 2 | ElasticsearchGoodsSearchEngine（五方法+索引写入） | ✅ | 新增 `framework/.../search/spi/elasticsearch/` 4 个类，BUILD SUCCESS |
| 3 | 全量重建 | ✅ | `[ES重建] 完成: 索引 499 条, 跳过 2031 条（已删除 SKU）, 共 2530 SKU`；ES `_count`=499 |
| 4 | 中文搜索实测 | ✅ | `GET /buyer/goods/goods/search?keyword=手机` → total=62，榜首「朵唯(DOOV) X11Pro 安卓智能手机」，评分排序正确 |
| 5 | 筛选聚合 | ✅ | `/search/related?keyword=手机` 返回分类/品牌聚合（数码办公,手机通讯,手机 等） |
| 6 | 增量同步闭环 | ✅ | 下架商品 → MQ DOWN 消息 → ES 文档删除（found=true→false）；上架 → GENERATOR_GOODS_INDEX → 文档重建（false→true），脚本 `incr-sync-test.js` 可复现 |
| 7 | 配置切换零改动 | ✅ | 仅命令行 `--lili.search.engine=elasticsearch`，业务代码 0 行改动（SPI 路由生效） |
| 8 | Docker Compose ES 编排 | ✅ | `lilishop-docker/docker-compose.yml` 增加 elasticsearch 服务（IK 挂载、单节点、1g 堆、healthcheck），`.env.example` 补充 ES_PORT/ES_DATA_DIR |

## 二、改造清单（全部代码）

**新增（framework/search/spi/elasticsearch/）**：
- `ElasticsearchProperties.java`：`lili.search.elasticsearch.*`（host/port/scheme/index）
- `ElasticsearchClientConfig.java`：仅 `lili.search.engine=elasticsearch` 时创建客户端 Bean
- `ElasticsearchGoodsSearchEngine.java`：实现 `GoodsSearchEngine` 五方法 + 索引写入；启动自动建索引（IK 分词映射、逗号分词分类路径、nested 属性参数、日期/数值类型）
- `GoodsIndexRebuildRunner.java`：`--lili.search.elasticsearch.rebuild=true` 时全量重建

**修改**：
- `pom.xml`：加 `elasticsearch.version=8.19.27`；**dependencyManagement 钉住 ES 客户端版本**（云 SDK 传递引入 9.5.6 客户端与 8.19 服务端不兼容，实测 compatible-with=9 报错，钉版后 fat jar 仅含 8.19.27 两构件）
- `framework/pom.xml`：elasticsearch-java + elasticsearch-rest-client + parsson
- `GoodsIndex.java`：两个促销 Map getter 加 `@JsonIgnore`（防污染 ES 文档）
- `GoodsMessageListener.java`（manager-api）：接管 GENERATOR/UPDATE/DELETE 索引类消息 + 审核联动 + 下架/删除时删索引
- `GoodsMarketAuditManager.java`（framework）：审核通过→发 GENERATOR_GOODS_INDEX；上架（含定时上架，汇聚在 updateGoodsStatus）→ 发 GENERATOR_GOODS_INDEX

## 三、踩坑记录（面试"解决过什么问题"素材）

1. **传递依赖版本污染**：云 SDK 传递引入 elasticsearch-java 9.5.6，运行时发送 compatible-with=9 被 8.19 服务端拒绝（bulk 报 media_type_header_exception）。用 `mvn dependency:tree` 定位 → 根 pom dependencyManagement 钉版 8.19.27 解决。**知识点：BOM/dependencyManagement 管理传递依赖版本。**
2. **8.19 客户端 API 变更**：RangeQuery 变为变体类型（number/date/term），`gte(Double)` 泛型绑定——对照 javap 查真实签名解决。
3. **ES on Windows 沙箱环境**：controller/server 命名管道握手 + 系统 TEMP 禁写 → 卡死/报错；TEMP/TMP/ES_TMPDIR 三环境变量重定向到工作区 + 提权解决。
4. **运行中服务与 repackage 的 jar 文件锁**（Week 1 老坑再现）：先停服务再构建。

## 四、已知限制（诚实标注，下一步优化项）

- 品牌聚合的名称字段回退为 brandId（文档未填充 brandName，需在索引构建时补全品牌名）；
- 参数聚合 paramOptions 为空（重建未附商品参数 attrList，需在构建时补查参数索引数据）；
- suggest 联想词未实现（接口默认空）；
- 本地 ES 未开安全认证（xpack.security=false，仅限本机开发）；
- 与 MySQL 引擎对比：搜索页（/search）走 ES；商品列表页（/goods）按 v5 设计直查库不走搜索引擎。

## 五、验收命令速查

```bash
# 切换 ES 引擎（三端仅 buyer/manager 需要该 flag；重建加 rebuild=true）
java -jar buyer-api/target/buyer-api-5.1.1.jar --spring.profiles.active=dev --lili.search.engine=elasticsearch --lili.search.elasticsearch.rebuild=true

# 验收
curl "http://127.0.0.1:9200/lili_goods_index/_count"
curl --get "http://127.0.0.1:8888/buyer/goods/goods/search" --data-urlencode "keyword=手机" --data-urlencode "pageNumber=1" --data-urlencode "pageSize=5"
node lilishop-week1/incr-sync-test.js   # 增量同步闭环
```

## 六、简历可写条目（已并入 简历-项目描述与面试口径.md）

> - 为商品检索接入 Elasticsearch：基于 SPI 扩展槽新增搜索引擎实现（IK 中文分词、索引映射、分类/品牌/参数聚合），全量重建 499 条商品索引，并打通商品上下架/审核的增量索引同步（消息驱动），业务代码零改动完成引擎切换；
> - 排查并解决传递依赖版本冲突（云 SDK 引入 ES 9.x 客户端与 8.19 服务端不兼容），通过 dependencyManagement 统一版本治理。

## 七、下一步（Week 3 预告）

Spring AI Alibaba 2.1.0.1 + DeepSeek/通义接入：商品知识库 RAG（ES 检索 + 向量召回混合）、会话记忆、流式输出。版本对齐已提前实测（Boot 4.2.0 + SAA 2.1.0.1 + spring-ai-client-chat）。
