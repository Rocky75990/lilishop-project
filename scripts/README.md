# scripts

## incr-sync-test.js —— 增量同步闭环验收脚本

**前置**：buyer-api :8888（搜索）、manager-api :8887（商家端）、ES :9200 均运行中；商家测试账号（见脚本内常量，测试环境）。

**执行**：

```bash
node scripts/incr-sync-test.js
```

**流程**：登录商家 → 读取 ES 文档状态 → 下架商品 → 等待消费 → 检查文档已删除 → 上架 → 等待消费 → 文档重建 → 输出结论。

> 商品 ID / SKU ID 在脚本顶部常量；换环境时按实际数据修改。

## 验收命令

```bash
# 搜索（ES 引擎生效后）
curl --get "http://127.0.0.1:8888/buyer/goods/goods/search" --data-urlencode "keyword=手机"
# 聚合筛选器（分类/品牌/参数）
curl --get "http://127.0.0.1:8888/buyer/goods/goods/search/related" --data-urlencode "keyword=手机"
# ES 索引状态
curl "http://127.0.0.1:9200/lili_goods_index/_count"
```
