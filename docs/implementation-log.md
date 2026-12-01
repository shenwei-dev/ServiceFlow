# 实现记录

本文记录 ServiceFlow 的主要实现范围、关键技术取舍和验证结果。更细的业务规则以代码和 Flyway 脚本为准。

## 基线

- Java 17、Spring Boot 3.5.16、Spring Security、JWT
- MyBatis-Plus 3.5.18、Flyway 11、MySQL 8.4
- Flowable 7.2.0，用于报价人工审批
- Spring AI 1.1.8，用于可选的 Chat/Embedding 调用
- PostgreSQL 17 + pgvector 0.8，用于知识库向量检索
- Vue 3.5、TypeScript 5.9、Vite 8

## 阶段实现

### P0 工程基线

Maven 多模块、统一异常响应、UTC 时间、`X-Trace-Id`、健康检查、Docker Compose、Flyway V1、最小前端。

### P1 主数据、认证与权限

V2–V4 迁移；客户、产品型号、工程师、备件主数据；6 类角色、29 项权限；JWT；区域/工程师数据范围；统一分页、脱敏、审计和 12 个虚构演示用户。

### P2 报修与工单状态机

V5 迁移；手工报修、保修判断、人工确认转工单；工单状态机；状态历史；显式版本条件更新；取消幂等；工单列表、详情和时间线。

### P3 派单、SLA 与异常

V6 迁移；候选工程师过滤与评分；自动/手工派单；接单、拒单、改派；无候选人生成异常案例；SLA 响应/完成时限、暂停恢复、超时扫描与升级；异常案例基础表。

### P4 维修、备件、报价审批、验收与结算

V7 迁移；检查与维修记录；备件预占、领用、释放、归还及库存流水；条件更新防超卖；版本化报价；Flowable 审批与回调补偿；验收/返修；模拟结算；关单前完整性校验。

### P5 知识库与 RAG

V8 迁移；23 篇虚构种子文档；文档入库、切片、向量化和重新索引；MySQL 保存业务元数据，pgvector 保存向量；区域与文档类型过滤；引用回答；无依据固定拒答；问答日志。

默认使用 `hash-ngram-v1-384` 离线哈希和原文摘录，不调用外部模型。

### P6 AI 辅助

V9 迁移；`sf_ai_analysis` 审计表；AI 受理建议、工单总结、客户沟通草稿；结果只作为建议，强制人工确认，不直接修改业务状态。

启用模型后通过 Spring AI 的 `ChatClient` 调用 OpenAI 兼容接口。模型失败、超时、空响应或非法 JSON 时回退确定性规则，响应 `status=FALLBACK`，接口不返回 5xx。

### P7 异常调查 Agent

基于异常上下文执行只读工具编排，工具覆盖工单、SLA、候选工程师、备件和知识库。默认最多 6 步、10 秒，运行和每步调用写入 `sf_agent_run`、`sf_agent_step`。

该 Agent 不调用 LLM，也不自动派单、调拨或关单；异常处置必须由服务主管人工确认。

### P8 评测中心

V10–V11 迁移；3 个黄金集、17 条用例；同步执行评测并落库；指标包括分类/优先级准确率、Recall@K、MRR、引用精确率、拒答准确率、工具覆盖率和动作召回率。

### P9 报表与前端

只读报表接口提供工单、异常、SLA、库存和 AI 质量聚合；前端提供登录、看板、工单详情、异常处置、AI 受理、知识问答和评测报告页面，导航按后端权限渲染。

## Spring AI 迁移

- 引入 Spring AI BOM 1.1.8、`spring-ai-openai`、`spring-ai-client-chat`。
- `SpringAiConfig` 仅在 `SF_AI_ENABLED=true` 时创建 `OpenAiApi`、`OpenAiChatModel`、`EmbeddingModel` 和 `ChatClient`，默认关闭时不创建模型 Bean。
- P6 受理/总结/草稿使用 `ChatClient`；P5 知识回答使用 `ChatClient`，向量化使用 `EmbeddingModel`。
- 删除原自研 OpenAI HTTP 客户端，不再手写 `/chat/completions` 或 `/embeddings` 调用。
- 保留离线哈希、原文摘录、规则回退、P7 确定性 Agent 和自有 pgvector 检索/引用/拒答逻辑。

## 验证

- 后端：`mvn -B -ntp clean test`，117 个测试、28 个测试类全部通过。
- 前端：`npm run build` 通过，包含 `vue-tsc` 类型检查。
- 容器联调：MySQL、Redis、pgvector 均已实际启动验证。
- AI 成功路径：本地 OpenAI 兼容 stub 验证了 Chat 与 Embedding 请求、Bearer key、模型名和完整受理响应；未使用真实模型 key。
- AI 失败路径：不可达地址下受理、总结和草稿均回退 `FALLBACK`，业务状态不变。

## 已知限制

- 真实模型供应商的生成质量、限流、P95 时延未验证。
- 异常 Agent 不支持 LLM 自主规划或 tool calling。
- 结算为模拟台账，不接支付、发票或退款。
- 未实现应用/前端容器化和生产级安全加固。
- 前端 JWT 存在 `localStorage`，生产环境应改为更安全的会话方案。
- 库存预警为全局仓库口径，AI 质量报表未按区域拆分。
