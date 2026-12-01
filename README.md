# ServiceFlow

ServiceFlow 是一个企业售后维修与工单协同平台，覆盖报修受理、保修判断、派单、SLA、维修、备件、报价审批、验收、结算和关单。除核心工单流程外，还包含知识库 RAG、AI 辅助、异常调查 Agent、评测中心和运营看板。

## 功能

- 工单闭环：手工报修 → 确认转工单 → 派单/接单/拒单/改派 → 检查维修 → 备件预占/领用 → 版本化报价 → Flowable 审批 → 验收/返修 → 模拟结算 → 关单。
- 权限与数据范围：`Spring Security + JWT`，6 类角色、29 项权限；调度员和工程师按区域/本人范围过滤，范围外返回 404。
- SLA：按优先级生成响应/完成时限，支持接单响应、暂停/恢复、超时扫描和升级；关键状态变更写入状态历史与审计。
- 备件与报价：库存可用量校验、条件更新防超卖、预占/领用/释放/归还流水；报价按版本管理，非保修工单需审批通过后才能继续维修。
- 知识库：文档入库、切片、向量化、pgvector 检索、引用回答和无依据拒答；支持重新索引、归档和问答日志。
- AI 辅助：受理建议、工单总结、客户沟通草稿。默认使用确定性规则；启用后通过 Spring AI 调用 OpenAI 兼容模型，失败自动回退，不写业务状态。
- 异常 Agent：只读查询工单、SLA、候选工程师、备件和知识库，输出结论、建议动作、风险与置信度；最多 6 步、10 秒，必须人工确认。
- 评测与报表：3 个黄金集、17 条用例，计算分类/优先级准确率、Recall@K、MRR、引用精确率、拒答准确率等；提供运营看板和 AI 质量报表。
- 前端：登录、看板、工单、异常、AI 受理、知识问答和评测页面，按后端权限动态显示导航。

## 技术栈

| 层次 | 技术 |
|---|---|
| 后端 | Java 17、Spring Boot 3.5.16、Spring Security、JWT、MyBatis-Plus 3.5.18、Flyway 11 |
| AI | Spring AI 1.1.8 |
| 流程与数据 | Flowable 7.2.0、MySQL 8.4、PostgreSQL 17 + pgvector 0.8 |
| 前端 | Vue 3.5、TypeScript 5.9、Vite 8 |
| 测试与部署 | JUnit 5、H2、Docker Compose |

## 目录结构

```text
serviceflow/
  serviceflow-server/          Spring Boot 后端
    src/main/java/com/serviceflow/
      auth/ workorder/ dispatch/ sla/ parts/ quote/ repair/ settlement/
      knowledge/ aiassist/ exceptioncase/ evaluation/ report/
    src/main/resources/db/migration/   Flyway V1–V11
    src/test/                          单元与集成测试
  serviceflow-web/             Vue 3 前端
  deploy/docker-compose.yml    MySQL、Redis、pgvector
  docs/implementation-log.md   分阶段实现记录
```

## 本地运行

要求：JDK 17、Maven 3.9+、Node 24+、Docker Desktop。

### 1. 配置环境变量

```powershell
Copy-Item .env.example .env
```

编辑 `.env`，替换其中所有 `replace-with-...` 占位符。至少需要设置：

- `MYSQL_ROOT_PASSWORD`、`MYSQL_PASSWORD`、`SF_DB_PASSWORD`
- `REDIS_PASSWORD`、`SF_REDIS_PASSWORD`
- `SF_JWT_SECRET`（至少 32 字节）
- `SF_DEV_USER_PASSWORD`（演示账号共用口令）
- `SF_KNOWLEDGE_DB_PASSWORD`

`MYSQL_PASSWORD` 与 `SF_DB_PASSWORD` 保持一致，`REDIS_PASSWORD` 与 `SF_REDIS_PASSWORD` 保持一致，`SF_KNOWLEDGE_DB_PASSWORD` 与 Compose 的 PostgreSQL 密码一致。

### 2. 启动基础设施

```powershell
docker compose --env-file .env -f deploy/docker-compose.yml up -d --wait
```

### 3. 启动后端

```powershell
foreach ($line in [System.IO.File]::ReadAllLines((Join-Path (Get-Location) '.env'), [System.Text.Encoding]::UTF8)) {
  if ($line -match '^\s*([A-Za-z0-9_]+)=(.*)$') { [Environment]::SetEnvironmentVariable($Matches[1], $Matches[2]) }
}

mvn -B -ntp -DskipTests package
java -jar serviceflow-server/target/serviceflow-server-0.1.0-P0.jar
```

首次启动会执行 Flyway V1–V11，创建 Flowable `ACT_*` 表，并初始化 12 个虚构演示用户。知识库启动任务会把 23 篇种子文档切片并写入 pgvector。

### 4. 启动前端

```powershell
cd serviceflow-web
npm ci
npm run dev
```

打开 `http://localhost:5173`，使用 `.env` 中的 `SF_DEV_USER_PASSWORD` 登录。常用账号：

- `manager01`：看板、异常处置、评测
- `cs01`：报修、AI 受理
- `dispatcher-east`：区域派单
- `engineer-e01`：工程师范围
- `admin`：全量权限

## AI 配置

默认 `SF_AI_ENABLED=false`，不创建模型 Bean，使用离线哈希向量、原文摘录和规则建议。需要接入模型时，在 `.env` 中设置：

```dotenv
SF_AI_ENABLED=true
SF_AI_EMBEDDING_PROVIDER=openai
SF_AI_ANSWER_GENERATOR=openai
SF_AI_BASE_URL=https://api.openai.com
SF_AI_API_KEY=sk-...
SF_AI_CHAT_MODEL=gpt-4o-mini
SF_AI_EMBEDDING_MODEL=text-embedding-3-small
```

`SF_AI_BASE_URL` 可以填服务地址，也可以填带 `/v1` 的地址。模型调用统一由 Spring AI 的 `ChatClient`/`EmbeddingModel` 完成；调用失败、超时或返回非法 JSON 时回退规则，接口仍返回 200，响应标记 `status=FALLBACK`。

## 主要接口

| 方法 | 路径 | 说明 |
|---|---|---|
| POST | `/api/v1/auth/login` | 登录并获取 JWT |
| POST | `/api/v1/service-requests` | 登记报修 |
| POST | `/api/v1/service-requests/{id}/confirm` | 确认转工单 |
| GET/POST | `/api/v1/work-orders`、`/work-orders/{id}/dispatch` | 工单查询与派单 |
| POST | `/api/v1/knowledge/ask` | 知识库问答 |
| POST | `/api/v1/ai/triage` | AI 受理建议 |
| POST | `/api/v1/ai/work-orders/{id}/summary` | 工单总结 |
| POST | `/api/v1/ai/work-orders/{id}/customer-reply` | 客户沟通草稿 |
| POST | `/api/v1/exceptions/{id}/agent-runs` | 启动异常调查 Agent |
| POST | `/api/v1/evaluations/runs` | 运行评测 |
| GET | `/api/v1/reports/dashboard` | 运营看板 |
| GET | `/api/v1/reports/ai-quality` | AI 质量报表 |
| GET | `/api/v1/health` | 健康检查 |

所有列表统一返回 `items/page/size/total/totalPages/truncated`；错误响应包含 `code/message/details/traceId/timestamp`。完整接口和权限见各模块 `Controller`。

## 测试

```powershell
mvn -B -ntp clean test
```

当前后端共 117 个测试、28 个测试类，覆盖权限、工单状态机、派单并发、SLA、备件、报价审批、RAG、AI 回退、Agent、评测和报表。测试使用 H2 和本地 OpenAI 兼容 stub，不依赖 Docker；真实 MySQL/Redis/pgvector 容器联调也已执行。

```powershell
cd serviceflow-web
npm ci
npm run build
```

前端构建会先执行 `vue-tsc` 类型检查，再由 Vite 生成生产包。


## 文档

- `deploy/docker-compose.yml`：本地基础设施。
- `.env.example`：完整环境变量示例。
