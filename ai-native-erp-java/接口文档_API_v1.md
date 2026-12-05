# AI Native ERP · 开放接口文档 v1

> 后端：Java 8 + Spring Boot 2.7，端口 `8766`
> 前端：独立 React 18 + Vite + TypeScript + Ant Design 5 + Ant Design X（端口 `5173`）
> 机器可读规范：[`docs/openapi.yaml`](docs/openapi.yaml)（OpenAPI 3.0.3，47 个路径）

---

## 1. 架构与通信约定

```
React 前端 (5173)  ──Vite proxy / CORS──▶  Java API (8766)  ──▶  MySQL / JSON 双模存储
        │                                      │
        └── SSE 实时接收 Agent 计划/工具事件    └── 领域事件总线 → 8 大模块联动
```

| 项目 | 约定 |
|---|---|
| Base URL | `http://127.0.0.1:8766/api/v1` |
| 前端开发代理 | `http://localhost:5173/api/v1` → `http://127.0.0.1:8766` |
| 请求格式 | `application/json; charset=UTF-8` |
| 响应格式 | `application/json; charset=UTF-8`；SSE 为 `text/event-stream` |
| 时间 | ISO-8601 本地时间字符串，如 `2026-11-26T22:30:00.123` |
| 金额 | `BIGINT`，单位 **分**（如 76500 = ¥765.00） |
| 分页 | `page` 从 1 起，`page_size` 默认 20、最大 200 |
| 链路 ID | 服务端生成 `request_id`，同时响应 `X-Request-Id`；客户端可透传该请求头 |
| 鉴权 | 当前版本未启用；已在 OpenAPI 预留 `BearerAuth`，接入后全端点生效 |
| CORS | 已放行 `/api/**`，生产环境应收紧 `allowedOriginPatterns` |

### 1.1 统一响应 envelope

```json
{
  "code": "0",
  "message": "ok",
  "request_id": "REQ202611262230000001",
  "data": { "order_id": "SO202611262230010001" },
  "meta": { "page": 1, "page_size": 20, "total": 8, "total_pages": 1 }
}
```

- `code = "0"` 表示成功；非 0 为业务错误码，`data` 为 `null`。
- `meta` 仅在分页端点出现。
- 前端应先用 `code` 判断，再读 `data`；不要依赖 HTTP 状态单独判断。

### 1.2 错误码

| code | HTTP | 含义 | 前端处理 |
|---|---|---|---|
| `0` | 200/201 | 成功 | 正常渲染 |
| `40001` | 400 | 参数错误 / 缺少必填项 | 表单校验提示 |
| `40002` | 404 | 资源不存在 | 空状态页 |
| `40003` | 409 | 状态冲突 | 提示刷新后重试 |
| `40004` | 422 | 业务状态不可执行（如库存不足、工单已完工） | 展示 message |
| `40101` | 401 | 未认证（预留） | 跳转登录 |
| `40301` | 403 | 无权限（预留） | 无权限提示 |
| `42901` | 429 | 触发限流（预留） | 退避重试 |
| `50001` | 500 | 内部错误 | 上报 request_id |

错误示例：

```json
{ "code": "40002", "message": "客户不存在：C999", "request_id": "REQ202611262230000002", "data": null }
```

---

## 2. AI 对话接口（SSE 流式）

### 2.1 端点

| 端点 | 用途 |
|---|---|
| `POST /agent/chat/stream` | **推荐**。SSE 流式返回意图、计划、确认门控、工具调用过程与最终结果 |
| `POST /agent/chat` | 同步兜底，一次性返回 `plan / trace / results` |
| `POST /agent/confirm` | 用户在回路确认高风险计划并继续执行 |
| `GET /agent/traces?request_id=` | 按 request_id 回放完整决策链 |

### 2.2 请求

```json
{
  "text": "给 C001 下单 300 套 L5",
  "session_id": "sales-console-01"
}
```

`text` 为用户输入文本（必填，字段名统一为 `text`）；`session_id` 用于关联确认门控：同一会话的「确认」才能执行待定计划。

### 2.3 SSE 事件协议

每条事件格式：

```
event: plan
data: {"event":"plan","at":"2026-11-26T22:30:00.123","data":{"request_id":"REQ...","plan_id":"PLAN...","steps":[...],"high_risk":true}}

```

| 事件名 | 时机 | `data` 关键字段 |
|---|---|---|
| `run_start` | 请求开始 | `request_id`, `session_id`, `message` |
| `intent_parsed` | 意图识别完成 | `intent`, `slots` |
| `plan` | 计划生成完成 | `plan_id`, `steps`, `high_risk` |
| `gate` | 进入/通过确认门控 | `status=waiting\|approved`, `reason`, `plan_id` |
| `tool_start` | 每个工具开始执行 | `tool`, `domain`, `args` |
| `tool_end` | 工具执行结束 | `tool`, `status`, `result`, `elapsed_ms` |
| `done` | 全流程结束 | 与同步接口一致的完整结果（含 `confirmation_required`） |
| `error` | 异常终止 | `message` |

- 心跳：连接建立后发送 `: connected` 注释行。
- 超时：服务端 5 分钟；前端应支持断线重连或用同步接口兜底。
- `done` 的 `confirmation_required=true` 时，前端应展示确认按钮，调用 `/agent/confirm`。

### 2.4 调用示例

```bash
curl -N -X POST http://127.0.0.1:8766/api/v1/agent/chat/stream \
  -H 'Content-Type: application/json' \
  -d '{"text":"给 C001 下单 10 套 L5","session_id":"demo"}'
```

React/Ant Design X 中的解析骨架：

```ts
const res = await fetch('/api/v1/agent/chat/stream', {
  method: 'POST',
  headers: { 'Content-Type': 'application/json' },
  body: JSON.stringify({ text: message, session_id: sessionId })
});
const reader = res.body!.getReader();
const decoder = new TextDecoder();
let buffer = '';
while (true) {
  const { done, value } = await reader.read();
  if (done) break;
  buffer += decoder.decode(value, { stream: true });
  const blocks = buffer.split('\n\n');
  buffer = blocks.pop() ?? '';
  for (const block of blocks) {
    let event = 'message';
    let payload = '';
    for (const line of block.split('\n')) {
      if (line.startsWith('event:')) event = line.slice(6).trim();
      if (line.startsWith('data:')) payload += line.slice(5).trim();
    }
    if (payload) {
      const frame = JSON.parse(payload) as AgentEvent;
      onAgentEvent(event, frame);   // plan → ThoughtChain, tool_* → 工具卡片
    }
  }
}
```

### 2.5 两段式确认流程

1. `POST /agent/chat/stream` 发送高风险指令 → 收到 `plan` + `gate(status=waiting)` + `done(confirmation_required=true)`。
2. 前端展示计划与「确认执行」按钮。
3. 点击后 `POST /agent/confirm` `{session_id}` → 返回实际执行结果，`request_id` 与 trace 保持关联。
4. `GET /agent/traces?request_id=...` 查看完整决策链（waiting → done）。

---

## 3. 端点清单

### 3.1 系统与主数据

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/health` | 健康检查 |
| GET | `/modules` | 前端菜单模块清单 |
| GET | `/state` | 22 张逻辑表全量快照 |
| POST | `/system/reset` | 重置数据并注入种子数据 |
| GET | `/customers?page&page_size&keyword` | 客户分页 |
| GET | `/customers/{customerId}` | 客户详情 |
| GET | `/products?page&page_size` | 产品分页 |

### 3.2 业务模块

| 方法 | 路径 | 说明 |
|---|---|---|
| POST | `/sales/orders` | 创建订单（`confirmed=false` 预览 / `true` 落库） |
| GET | `/sales/orders?page&customer_id&status` | 订单分页 |
| GET | `/sales/orders/{orderId}` | 订单详情 |
| POST | `/sales/orders/{orderId}/payment` | 收款 |
| POST | `/sales/orders/{orderId}/return` | 退货 Saga |
| GET | `/inventory/stock?product_id` | 库存查询 / 汇总 |
| GET | `/inventory/alerts` | 安全库存预警 |
| GET | `/inventory/movements?page&product_id` | 出入库流水 |
| POST | `/inventory/movements` | 出入库操作 |
| POST | `/production/work-orders` | 创建工单（BOM 展开） |
| GET | `/production/work-orders?page&status` | 工单分页 |
| POST | `/production/work-orders/{id}/complete` | 完工入库 |
| GET | `/production/lines/{pipelineId}` | 产线视图（3D 工厂数据） |
| GET | `/procurement/purchase-orders` | 采购订单分页 |
| POST | `/procurement/purchase-orders/receive` | 采购收货 |
| GET | `/finance/receivables` / `/finance/payables` | 应收 / 应付 |
| GET | `/hr/employees` | 员工分页 |
| PATCH | `/hr/employees/{id}/performance` | 增减绩效 |
| GET | `/service/tickets` / `/service/returns` | 客服工单 / 退货 Saga |

### 3.3 AI Native 模块

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/hardware/devices` | 设备列表 |
| GET | `/hardware/events?page&device_id` | 硬件事件分页 |
| POST | `/hardware/scans` | 扫码出入库，code 格式 `PRODUCT\|QTY\|in\|out` |
| POST | `/hardware/sensors/sample` | 单传感器采样 |
| POST | `/hardware/sensors/tick` | 批量采样所有传感器 |
| GET | `/pipelines?page` | 流水线分页 |
| GET | `/pipelines/components` | 3D 组件库（10 种） |
| GET | `/pipelines/{id}` | 流水线详情 |
| POST | `/pipelines` | 保存流水线（含组件布局） |
| DELETE | `/pipelines/{id}` | 删除流水线 |
| POST | `/pipelines/{id}/status` | 上线/下线 |
| GET | `/analytics/overview` | 飞轮总览 |
| GET | `/analytics/trend` | 按天趋势 |
| GET | `/analytics/records?kind&limit` | 飞轮明细 |
| GET | `/events?page&event_type&status` | 领域事件分页 |
| GET | `/events/dead-letters` | 死信队列 |
| POST | `/events/dispatch` | 手动投递 pending 事件 |
| GET | `/sagas` | Saga 记录 |
| POST | `/scenarios/run` | 一键端到端剧本（9 项验收） |

---

## 4. 关键请求/响应示例

### 4.1 创建订单（两段式）

```http
POST /api/v1/sales/orders
Content-Type: application/json

{
  "customer_id": "C001",
  "delivery_date": "2026-12-15",
  "confirmed": false,
  "items": [{ "product_id": "P001", "qty": 300, "price": 255 }]
}
```

预览响应（HTTP 200）：`data` 含 `status=预览`、`total_amount=76500`；不写库、不触发事件。

将 `confirmed` 改为 `true` 后响应 HTTP 201：

```json
{
  "code": "0",
  "message": "ok",
  "request_id": "REQ202611262230010001",
  "data": {
    "order_id": "SO202611262230010001",
    "customer_id": "C001",
    "total_amount": 76500,
    "status": "已确认",
    "items": [{ "product_id": "P001", "qty": 300, "price": 255, "amount": 76500 }],
    "events": "sales.order.confirmed 已发布并投递"
  }
}
```

### 4.2 扫码入库

```http
POST /api/v1/hardware/scans
{ "device_id": "SCAN-01", "code": "RM01|200|in" }
```

返回 `data.scan`（解析结果）、`data.inventory`（before/after）、`data.event`（硬件事件）。

### 4.3 飞轮总览

`GET /api/v1/analytics/overview` 返回：

```json
{
  "code": "0", "message": "ok", "request_id": "REQ...",
  "data": {
    "total_records": 3,
    "sales_amount_fen": 76500,
    "production_qty": 300,
    "logistics_qty": 200,
    "by_kind": { "logistics": 1, "production": 1, "sales": 1 },
    "by_date": { "2026-11-26": 3 },
    "by_product": { "P001": 300 },
    "by_customer": { "C001": 76500 },
    "by_direction": { "in": 200 },
    "stages": [
      { "name": "洞察", "desc": "销售/生产/物流数据沉淀", "value": 3 },
      { "name": "决策", "desc": "事件驱动跨模块联动", "value": 6 }
    ]
  }
}
```

### 4.4 剧本验收

`POST /api/v1/scenarios/run` 返回 `data.ok` 与 `data.checks`（10 项），覆盖签单→预留→工单→采购→扫码→传感→完工→回款→飞轮。

---

## 5. React 前端对接约定

### 5.1 技术栈

`React 18` + `Vite` + `TypeScript` + `Ant Design 5` + `@ant-design/x`（AI 会话组件：Bubble / Sender / ThoughtChain / Suggestion）。

### 5.2 组件映射

| 界面能力 | 接口 / 事件 | 组件 |
|---|---|---|
| AI 助理对话 | `/agent/chat/stream` + `/agent/confirm` | `useXChat` + `Bubble.List` + `Sender` |
| 计划与工具执行过程 | `plan` / `tool_start` / `tool_end` | `ThoughtChain` |
| 高风险确认 | `gate(status=waiting)` | `Modal.confirm` / 内联确认卡片 |
| 决策链回放 | `/agent/traces?request_id=` | `Timeline` / `Descriptions` |
| 各模块数据表 | 分页端点 | `Table`，`page/page_size` ↔ `meta` |
| 飞轮看板 | `/analytics/overview` `/trend` | 卡片 + 图表 |
| 3D 工厂 | `/production/lines/PL001` | 新窗口打开后端 `/factory.html`（Three.js） |

### 5.3 Vite 代理

```ts
server: {
  proxy: {
    '/api': { target: 'http://127.0.0.1:8766', changeOrigin: true }
  }
}
```

### 5.4 类型定义

前端在 `src/types/api.ts` 定义 `ApiEnvelope<T>`、`PageMeta`、`AgentEvent`、`AgentChatResult` 等；后端 OpenAPI YAML 作为契约源，类型定义需与之保持一致。

---

## 6. 兼容性与迁移

- 旧 `/api/**` 端点全部保留，响应格式 `{ok, data, error}` 不变；新客户端请使用 `/api/v1/**`。
- 旧 `/api/copilot` 与 `/api/copilot/confirm` 仍转发到 Agent，但缺少 SSE 与统一错误码。
- 旧端点与 v1 共享同一领域服务和存储；数据一致。
- 建议迁移顺序：AI 助理 → 总览/飞轮 → 各业务模块 → 硬件/流水线。

## 7. 验收清单

- [ ] `GET /api/v1/health` 返回 `code=0` 且含 `X-Request-Id` 响应头
- [ ] 分页端点 `meta.total_pages` 正确，`page_size` 超过 200 被截断
- [ ] 错误响应 `code=40001/40002` 与 HTTP 400/404 对应
- [ ] 创建订单 `confirmed=false` 不写库，`true` 触发事件级联
- [ ] SSE 流依次收到 `run_start → plan → tool_start/tool_end → done`
- [ ] 高风险意图出现 `gate(waiting)`，`/agent/confirm` 后 trace 状态由 waiting 变 done
- [ ] `GET /api/v1/agent/traces?request_id=` 可回放完整决策链
- [ ] 前端 5173 通过代理访问 8766 无 CORS 报错

---

## 8. v2.0.0 新增端点（多模块联动）

以下端点均为 `/api/v1` 前缀，沿用统一 envelope（`code=0` 成功）。所有创建类端点为 `POST`，查询为 `GET`。

### 8.1 生产：产品与产线

| 方法 | 路径 | 说明 |
|---|---|---|
| POST | `/products` | 新建产品（必填 name、pipeline_id 或 pipeline_ids；支持 specs/bom/price_tiers/description） |
| GET | `/product-pipelines` | 产品↔产线关联列表（分页） |
| GET | `/products/{productId}/pipelines` | 某产品关联的产线（多对多） |
| GET | `/pipelines/{pipelineId}/products` | 某产线可生产的产品 |
| POST | `/production/work-orders/{id}/complete-v2` | 完工：按 BOM 扣生产资料 + 成品入库 |

`POST /products` 示例：
```json
{
  "name": "LED前照灯 L6", "list_price": 999, "pipeline_id": "PL001",
  "specs": {"电压": "12V"},
  "bom": [{"material_id": "RM01", "qty_per_unit": 2}],
  "price_tiers": [{"min_qty": 1, "price": 950}, {"min_qty": 100, "price": 899}],
  "description": "高阶车型"
}
```

### 8.2 销售：客服工单联动

| 方法 | 路径 | 说明 |
|---|---|---|
| POST | `/service/tickets` | 创建客服工单（可从 order_id 带出客户；type_code=complaint/refund/quality） |

示例：`{"order_id":"SO...","type_code":"refund","title":"灯罩破损退款","priority":"high"}`

### 8.3 库存：分类 / 质检 / 入库 / 物流

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/inventory/by-category` | 按库存分类汇总（material/semi/finished/scrap） |
| POST | `/inventory/inspections` | 采购到货生成质检单（pending） |
| GET | `/inventory/inspections` | 质检单列表（分页） |
| POST | `/inventory/inspections/inspect` | 质检判定：pass 时生成入库单并真实入库 |
| POST | `/inventory/inbounds` | 手动创建入库单 |
| GET | `/inventory/inbounds` | 入库单列表（分页） |
| POST | `/logistics` | 创建物流单（ref_type=sales/purchase，回写关联单据） |
| GET | `/logistics` | 物流单列表（分页） |
| POST | `/logistics/{id}/status` | 更新物流状态（pending/shipped/delivered） |

`POST /inventory/inspections/inspect` 示例：
```json
{"inspection_id":"QC...","result":"pass","passed_qty":9,"warehouse":"上海仓","category":"material"}
```

### 8.4 采购：分类与采购单

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/procurement/categories` | 采购分类列表 |
| POST | `/procurement/categories` | 新建采购分类 |
| POST | `/procurement/purchase-orders` | 创建采购单；生产资料类联动库存（待入库+待质检）+ 生成借贷分录 |

示例：`{"product_id":"RM01","qty":50,"category":"PC01","supplier":"华星光电","unit_price":45}`

### 8.5 财务：借贷分录

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/finance/ledger` | 借贷分录列表（分页，voucher_no 分组） |

规则：销售单 → 借 1122 应收账款 / 贷 6001 主营业务收入；采购单 → 借 1403 原材料 / 贷 2202 应付账款。每笔业务两条分录，金额相等方向相反。

### 8.6 人事 / 客服 / AI 配置

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/hr/roles` | 角色清单（销售/采购/生产/财务/人事/客服/管理员） |
| POST | `/hr/roles` | 新建角色 |
| POST | `/hr/employees/{id}/role` | 给员工分配角色（body: role_id） |
| GET | `/service/ticket-types` | 工单类型清单 |
| POST | `/service/ticket-types` | 新建工单类型 |
| GET | `/agent/models` | AI 模型配置列表（分页 envelope，api_key 脱敏；支持 keyword/sort_by/sort_order） |
| POST | `/agent/models` | 新增模型配置；扩展字段 system_prompt/max_tokens/description 收进 extra |
| PATCH | `/agent/models/{configId}` | 更新模型配置（脱敏 key 不会被写回） |
| DELETE | `/agent/models/{configId}` | 删除模型配置 |

### 8.8 v3 全局能力：分页 / 排序 / 搜索

所有列表接口统一支持以下查询参数（在 `meta` 中回传实际生效值）：

| 参数 | 默认 | 说明 |
|---|---|---|
| `page` | 1 | 页码，从 1 起 |
| `page_size` | 20 | 每页条数，上限 200 |
| `keyword` | 空 | 关键词搜索，大小写不敏感；各接口按业务字段匹配 |
| `sort_by` | 时间字段 | 排序字段；默认按 created_at/recorded_at/occurred_at/at 倒序 |
| `sort_order` | desc | asc/desc；指定 sort_by 但未传时默认 asc |

响应示例：
```json
{"code":"0","message":"ok","request_id":"REQ...",
 "data":{"items":[...]},
 "meta":{"page":1,"page_size":20,"total":42,"total_pages":3,
         "sort_by":"created_at","sort_order":"desc","keyword":""}}
```

### 8.9 v3 新增业务端点

| 方法 | 路径 | 说明 |
|---|---|---|
| POST | `/customers` | 新建客户（销售单据客户下拉数据源） |
| PATCH | `/products/{productId}` | 修改产品（名称/价格/规格/BOM/阶梯价/产线关联） |
| GET | `/inventory/materials` | 生产资料库存（生产/销售选料下拉，category=material） |
| GET | `/procurement/materials` | 生产物料清单（采购选料，与库存同源） |
| POST | `/production/work-orders/{id}/schedule-preview` | 排产预览：按 BOM 生成可改领料清单，不扣库存 |
| POST | `/production/work-orders/{id}/schedule` | 确认排产：生成物料领用单并同步扣库存；body: {materials:[{material_id,qty}]} |
| GET | `/production/material-issues` | 物料领用单列表（含 status=shortage 缺料单） |
| GET | `/inventory/inspections/{id}` | 质检单详情：{inspection, inbounds, purchase, stock} |

### 8.7 SSE 事件变化

`run_start` 事件新增 `model` 字段（当前启用的模型配置摘要，不含 api_key 明文）：
```json
{"event":"run_start","data":{"request_id":"REQ...","model":{"provider":"mock","model":"mock-agent"}}}
```

`done` 事件的 `results[].result` 中，`query_stock` 返回 `{rows, total_on_hand, total_reserved, available, summary}`，前端据此渲染库存表格。
