# 部署配置（本机实测环境）

- docker-compose.yml：MySQL + Redis + Elasticsearch 8.19.27（含 IK 插件挂载）+ RocketMQ 5.3.2（namesrv/broker）
- config/rocketmq-broker.conf：单机 Broker 配置（autoCreateTopic、存储路径）
- IK 插件获取：https://release.infinilabs.com/analysis-ik/stable/elasticsearch-analysis-ik-8.19.27.zip（解压到 init/ik）
- 详见 docs/ 三份报告
