# RAG Demo: Spring Boot + Spring AI + pgvector

一个基于 Spring Boot 的检索增强生成（RAG）最小验证工程。目标不是做一个产品，而是验证 RAG 工程化中的几个关键控制点：检索阈值、文档版本过滤、无答案兜底、成本可控性。

## 技术栈

| 组件 | 选择                                  | 理由 |
| :--- |:--------------------------------------| :--- |
| 应用框架 | Spring Boot 3.4 + Java 17             | 复用已有 Spring 生态经验 |
| 生成模型 | DeepSeek API（OpenAI 兼容格式）       | 成本低、无需本地 GPU 跑大模型，推理质量有保障 |
| Embedding | Ollama + `qwen3-embedding:8b`（本地） | 3090 可流畅运行，4096 维，数据不出本地 |
| 向量存储 | PostgreSQL 18 + pgvector              | 与现有 PostgreSQL 技术栈一致，无需引入额外中间件 |
| 文档解析 | Apache PDFBox                         | 轻量，适合技术书籍类文本型 PDF |

## 架构

## 已验证的控制点

### 1. 检索阈值控制
- 通过阈值扫描发现，`threshold=0.2` 是当前知识库的合理平衡点：低于它召回过多无关片段，高于它漏掉相关内容。
- 无答案问题的 top-1 相似度普遍低于 0.15，有答案问题普遍高于 0.5，为阈值设定提供了数据依据。

### 2. 无答案兜底
- Prompt 明确约束“仅根据上下文回答，资料不足时直接说无法回答”。
- 实测“今天广州天气怎么样”返回“根据现有知识库无法回答该问题”，模型未编造。

### 3. 文档版本过滤
- 入库时写入 `status=active` 和 `version` 字段。
- 文档更新时将旧版本标记为 `inactive`，检索阶段通过 `metadata->>'status' = 'active'` 过滤，避免模型基于过期信息作答。
- 实测旧版本失效后同一问题正确返回兜底，新版本入库后恢复回答。

### 4. 成本可控性
- LLM 调用是条件触发的：只有检索到相关内容时才请求 DeepSeek API。
- 实测整个调试过程中 API 仅被请求 10 次，与有效问答次数完全对应。无答案问题不产生 token 成本。

## 已知缺陷与改进记录

### 缺陷：固定长度切块导致语义断裂(Fixed by retry with overlap)
- **现象**：问“决策树的原理是什么”时，关键词命中但模型回答到一半说“上下文中断”。
- **根因**：固定 800 字符切块在句子中间硬切，后半句因相似度分数不够未进入 top-5。
- **发现方式**：评测集中加入跨段落问题，人工标记“答案是否完整”。
- **改进方向**：增大重叠窗口（150 → 300）或改用段落边界感知切块，用同一评测集做对照实验。

## 评测

### Golden Dataset
`src/test/resources/golden-dataset.json` 包含三类问题：
- `answerable`：有答案问题，记录期望关键词和期望来源。
- `unanswerable`：无答案问题，验证兜底是否生效。
- `boundary`：跨段落/精确匹配类问题，用于检测语义断裂和检索盲区。

### 运行评测
```bash
./mvnw test -Dtest=RetrievalEvaluationTest
```

### 评测门禁（CI）

- `RetrievalEvaluationTest` 已加入阈值门禁断言（未达标直接失败）。
- 可通过 JVM 参数设置门禁阈值：
  - `-Drag.eval.minAnswerableHitRate=0.8`
  - `-Drag.eval.minUnanswerablePassRate=0.0`
- 示例：
```bash
./mvnw test -Dtest=RetrievalEvaluationTest \
  -Drag.eval.minAnswerableHitRate=0.9 \
  -Drag.eval.minUnanswerablePassRate=0.5
```

## 安全与限流

- 所有 API 端点默认启用 HTTP Basic 认证。
- 用户名/密码通过环境变量配置：
  - `RAG_API_USERNAME`（默认：`rag_user`）
  - `RAG_API_PASSWORD`（默认：`change-me`）
- 每个客户端（按 IP）每个端点启用固定窗口限流，默认每分钟 120 次：
  - `RAG_RATE_LIMIT_PER_MINUTE`

## 向量检索性能

- 当前 embedding 维度为 4096，pgvector ANN 索引（HNSW/IVFFLAT）在该维度下不可用（上限 2000 维）。
- 应用启动时会自动确保以下索引存在：
  - `vector_store_content_tsv_idx`（BM25/FTS 检索）
  - `vector_store_status_idx`
  - `vector_store_source_idx`
- 当 embedding 维度 ≤ 2000 时，应用会自动创建 `vector_store_embedding_ivfflat_idx`。
- 可通过 `RAG_VECTOR_INDEX_AUTO_CREATE=false` 关闭应用启动时的自动建索引流程。

## 混合检索（BM25 + Vector）

- `/rag/ask` 默认启用 Hybrid 检索：向量召回 + PostgreSQL FTS(BM25 风格) 召回，再使用 RRF 融合排序。
- 可配置：
  - `RAG_RETRIEVAL_MODE=hybrid|vector`
  - `RAG_BM25_TOP_N`
  - `RAG_VECTOR_TOP_N`
  - `RAG_RRF_K`
  - `RAG_BM25_WEIGHT`
  - `RAG_VECTOR_WEIGHT`
  - `RAG_TS_CONFIG`（默认 `simple`）

### 中文分词（Xunsearch/SCWS）

- 默认关闭：`RAG_TOKENIZER_MODE=none`
- 开启后会在写入文档时额外生成 `metadata.lexical_content`，BM25 查询也会先对 query 做同样分词：
  - `RAG_TOKENIZER_MODE=xunsearch`
  - `RAG_TOKENIZER_COMMAND=scws`
  - `RAG_TOKENIZER_ARGS="-i {input} -r 2"`
- 应用启动时会重建 `content_tsv` 列为：
  - `to_tsvector('simple', coalesce(metadata->>'lexical_content', content, ''))`
- 已入库的旧数据不会自动补全 `lexical_content`。如需最佳中文检索效果，请重新导入文档。

## LLM 弹性策略

- LLM 调用统一启用：超时 + 重试 + 熔断。
- 默认策略：
  - 超时：`RAG_LLM_TIMEOUT_MS=12000`
  - 重试次数：`RAG_LLM_RETRY_MAX_ATTEMPTS=2`
  - 重试退避：`RAG_LLM_RETRY_INITIAL_BACKOFF_MS=300`
  - 熔断阈值：`RAG_LLM_CIRCUIT_FAILURE_THRESHOLD=4`
  - 熔断打开时长：`RAG_LLM_CIRCUIT_OPEN_MS=20000`
- 当 LLM 不可用时，`/chat` 和 `/rag/ask` 会返回降级提示：`当前模型服务繁忙，请稍后重试。`

## API 契约与错误格式

- 所有成功响应采用统一包装：`{ "data": ... }`
- 统一错误响应格式：
  - `code`
  - `message`
  - `timestamp`
  - `path`
- 典型错误码：
  - `bad_request`（400）
  - `not_found`（404）
  - `llm_unavailable`（503）
  - `internal_error`（500）

## 面试展示：一页结果数据（模板）

| 指标 | 改造前 | 改造后 | 说明 |
| :--- | :---: | :---: | :--- |
| Answerable Hit Rate | 3/3 = 100% | 3/3 = 100% | 来自 `RetrievalEvaluationTest` |
| Unanswerable Pass Rate | 0/2 = 0% | 0/2 = 0% | 当前数据集该项仍弱，建议补样本 |
| 默认检索模式 | vector | hybrid | 已上线 BM25+Vector+RRF |
| LLM 弹性策略 | 无 | timeout+retry+circuit breaker | 故障时返回降级文案 |
| API 规范化 | 混合 String/Map | 统一 `{data:...}` + 统一错误体 | 一致性提升 |

> 注：当前数据集样本量较小（5题），结果用于工程能力验证，不代表线上质量上限。

## 故障演练脚本（3个情景）

### A. LLM 超时/不可用演练

```bash
# 1) 启动时强制超时很短（模拟超时）
export RAG_LLM_TIMEOUT_MS=10
# 重启应用后执行
curl -u rag_user:change-me -G "http://localhost:18080/rag/ask" \
  --data-urlencode "question=决策树的原理是什么？"
```

- 预期：返回“当前模型服务繁忙，请稍后重试。”或 `llm_unavailable`。
- 证据日志关键字：`llm call failed` / `llm circuit opened`。

### B. 检索链路异常演练（DB 断开）

```bash
# 停 PostgreSQL（示意）
# systemctl stop postgresql
curl -u rag_user:change-me -G "http://localhost:18080/rag/ask" \
  --data-urlencode "question=卷积层学习到的是什么？"
```

- 预期：统一错误体（`internal_error`），服务不崩。
- 证据日志关键字：`unexpected server error path=/rag/ask` + stacktrace。

### C. 回答截断恢复演练（跨段问题）

```bash
curl -u rag_user:change-me -G "http://localhost:18080/rag/ask" \
  --data-urlencode "question=决策树的原理是什么？"
```

- 预期：当首次回答有截断风险时，触发 retry 检索路径。
- 证据日志关键字：`rag.ask observed ...`、`rag.ask retry ...`。