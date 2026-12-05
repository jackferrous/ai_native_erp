# AI Native ERP · 制造业一体化智能运营系统

> 产品介绍文档 · 适用于 GitHub 项目首页浏览、方案汇报、售前演示与二次开发入门  
> 示例行业：汽车车灯制造；系统形态：可运行的 ERP / MES / WMS / QMS + AI Native 中台系统。页面已按生产系统口径组织，不使用演示态文案。

---

## 1. 产品定位

AI Native ERP 不是只展示界面的页面集合，而是一套把**业务系统、AI 能力、外部协作渠道和工厂可视化**连在一起的可运行系统。

它解决四类典型问题：

1. **业务数据割裂**：销售、采购、生产、库存、质量、财务各自为政，单据之间缺少上下游追溯。
2. **AI 停留在聊天层**：模型只会回答问题，不能安全调用业务能力，也没有权限与确认门控。
3. **现场作业依赖电脑**：采购收货、质量判定、生产报工、单据状态更新需要在移动端完成。
4. **工厂状态不可见**：流水线配置和真实设备、传感器、工单、产量、OEE 之间没有统一视图。

本系统以汽车车灯制造为示例行业，将上述能力统一到一套工程可运行、接口可验证、流程可追溯的架构中。

---

## 2. 适合谁看

| 角色 | 你能看到什么 |
| --- | --- |
| 企业管理者 | 从销售订单到生产、质量、库存、发货的全流程闭环，以及 AI 如何进入业务 |
| IT / 架构师 | 前后端分离架构、统一 API、RBAC、事件总线、状态机、AI 工具契约、外部渠道接入 |
| 销售 / 售前 | 可演示的产品能力、讲解话术、端到端场景与外部渠道亮点 |
| 生产 / 质量 / 仓储 | 工单、排产、领用出库、IQC/IPQC/OQC、WMS 台账、扫码追溯 |
| AI 工程师 | Function Calling、Dify Chatflow/Workflow、知识库分块、模型日志、人在回路确认 |
| 开发者 | 工程目录、启动方式、API 文档、验收脚本与扩展点 |

---

## 3. 能力总览

```mermaid
flowchart TB
  subgraph Channels[外部渠道]
    Web[React Web]
    Mini[微信小程序]
    QR[二维码 / 扫码枪]
    Feishu[飞书机器人]
    Dify[Dify 应用]
  end

  subgraph AI[AI Native 能力]
    Agent[AI 助理]
    Tools[AgentToolRegistry 工具中心]
    KB[ERP / 行业知识库]
    Logs[模型日志 / 会话持久化]
  end

  subgraph Core[业务核心]
    ERP[销售 / 采购 / 财务]
    MES[生产 / 工单 / 排产 / 报工]
    WMS[库存 / 库位 / 批次 / 流水]
    QMS[质检 / 放行 / NCR / CAPA]
  end

  subgraph Twin[工厂可视化]
    Sim[3D 仿真组件库]
    TwinBoard[数字孪生看板]
    Devices[设备 / 传感器 / 告警]
  end

  Web --> Core
  Mini --> QR --> Core
  Feishu --> Agent
  Dify --> Agent
  Dify --> KB
  Agent --> Tools --> Core
  Agent --> Logs
  Core --> TwinBoard
  Devices --> TwinBoard
  Sim --> TwinBoard
```

### 一句话概括

**前端能操作、后端能落库、AI 能调用、外部渠道能触达、扫码能追溯、工厂能看见。**

### 当前版本基线

- 页面文案生产化：工厂入口统一为「数字孪生工厂」，能力中心统一为「优化能力中心」，首页动作统一为「执行业务联动」。
- 排产计划默认 7 天，小时级显示，支持甘特拖拽改期与同产线多排期泳道。
- 单据动作统一收敛到详情抽屉，终态单据不显示更新入口。
- 二维码直达单据详情并自动打开；数量默认取剩余可处理量。
- 飞书消息按 ERP 用户身份解析，会话、待确认计划与 Dify 会话按用户隔离。
- 数字孪生工厂支持设备状态色、告警、OEE、工位下钻与历史事件回放高亮。

---

## 4. 技术栈

| 层 | 技术 |
| --- | --- |
| 前端 | React 18、Vite 5、TypeScript、Ant Design 5、Ant Design X、Recharts |
| 3D / 数字孪生 | Three.js 0.169、@react-three/fiber 8、@react-three/drei 9 |
| 后端 | Java 8、Spring Boot 2.7、Spring MVC、JdbcTemplate、Jackson |
| 数据库 | MySQL 8、HikariCP，`schema.sql` 自动建表 / 升级 |
| API | 统一 `/api/v1`，统一响应结构 `code / message / request_id / data / meta` |
| AI | 规则引擎、OpenAI Chat Completions、火山方舟 Responses、Dify Chatflow / Workflow |
| 外部渠道 | 飞书 Java SDK 2.8.3 长连接、ZXing 二维码、原生微信小程序 |
| 验证 | Python 验收脚本、Maven 单测、前端 typecheck / build |

---

## 5. 工程结构

```text
.
├── ai-native-erp-java/
│   ├── src/main/java/com/ainative/erp/
│   │   ├── api/v1/          # v1 REST API
│   │   ├── domain/          # ERP/MES/WMS/QMS 领域服务与状态机
│   │   ├── infra/           # RecordStore / MysqlStore / TableSpecs
│   │   ├── agent/           # AI 助理编排、工具注册、模型日志
│   │   ├── scan/            # 二维码解析、扫码作业编排
│   │   ├── feishu/          # 飞书长连接、消息落库、回复客户端
│   │   └── factory/         # 数字孪生聚合服务
│   ├── src/main/resources/db/schema.sql
│   ├── docs/                # 接口文档与各专题说明
│   └── scripts/             # 验收脚本
├── ai-native-erp-web/
│   ├── src/pages/           # 业务页面、AI 助理、数字孪生工厂、MES
│   ├── src/components/      # 数据表、仿真组件库
│   └── factory.html         # 独立数字孪生工厂入口
└── ai-native-erp-miniapp/
    ├── pages/scan/          # 扫码入口
    ├── pages/task/          # 扫码作业表单
    ├── pages/qrcode/        # 二维码标签生成
    └── pages/trace/         # 全流程追溯
```

---

## 6. 前端能力

### 6.1 统一工作台

前端采用 React + TypeScript + Ant Design，左侧按业务域分组：

- 系统：总览、AI 助理、用户管理、权限管理
- 业务模块：销售、生产、库存、采购、财务、人事、客服
- 生产执行（MES）：项目管理、工作日报、产线大屏、预警中心、加工单看板、报工、工艺路线、机台、不良品等
- AI Native：硬件接入、流水线管理、数据飞轮、事件流、优化能力中心

### 6.2 表格与详情交互

- 全量字段中文化，状态、质量状态、结果、分类、来源、编码统一展示中文。
- 列表支持搜索、分页、排序与明细弹窗。
- 单据类页面**列表不暴露操作入口**，动作统一放到详情抽屉，并按状态显示。
- 终态单据隐藏更新类操作，避免误操作破坏状态机。
- 金额统一按“元”展示，库存、采购、销售单据展示单位。
- 菜单显隐与直接 URL 访问使用同一权限口径，无权限页面展示 403 提示。

### 6.3 AI 助理界面

- 左侧会话列表，支持新建、切换、删除。
- 右侧对话区支持 SSE 流式返回。
- 模型配置按用户保存，一人一条 active 配置。
- 模型日志展示 provider、protocol、endpoint、耗时、原始响应摘要和工具调用。
- 高风险工具调用弹出确认门控。

### 6.4 数字孪生工厂入口

入口包括：

- 顶部“数字孪生工厂”按钮；
- 总览页“打开数字孪生工厂”；
- 流水线管理页“指定产线查看数字孪生工厂”；
- 独立页面 `factory.html`，支持 `?lines=PL001,PL002` 预选产线。

页面不再使用“微缩 / 沙盘”等演示态表述，视角切换统一为“等轴测 / 俯视 / 正视”。

---

## 7. 后端能力

### 7.1 统一 API 与存储

- 所有 v1 接口使用统一响应包装。
- `RecordStore` 抽象隔离业务逻辑与存储实现，支持 MySQL / JSON 快照。
- `TableSpecs` 管理逻辑表到物理表的映射。
- 未声明字段自动进入 `extra` JSON 列，读回展开，便于渐进式建模。
- `MysqlStore` 启动时检查并迁移新增列。

### 7.2 权限与审计

- 登录鉴权，`X-Auth-Token` 传递。
- 权限码采用 `模块:资源:动作`，例如 `inventory:quality:update`。
- 数据范围支持 `self / dept / all`：
  - 销售员只看自己；
  - 销售主管看组员；
  - 销售经理看下属；
  - 管理员可配置权限。
- 所有记录带 `created_by / updated_by` 审计字段。

### 7.3 状态机与业务一致性

系统对单据状态做了统一收敛：

- 销售订单状态机；
- 物流 `pending → shipped → delivered`，禁止回退，`delivered/cancelled` 为终态；
- 质检只允许 `pass/fail`，通过后可生成入库单；
- 入库 `pending → done`，重复确认幂等；
- 领用单 `pending/shortage → issued → done`；
- 采购终态禁止改回待质检，防止重复入库；
- 终态单据拒绝更新类动作。

### 7.4 业务闭环

#### 销售到发货

```text
销售订单 → 交期估算 → 预留库存 → 物流 shipped/delivered
        → 自动生成销售出库单 → 扣成品库存 + 释放预留 → 应收联动
```

#### 生产领用与完工

```text
工单排产 → 领用单 + 出库单(pending) → 扣料流水(order_id=出库单)
        → 领用确认 → 出库单 done → 工序报工 → IPQC → 完工入库
```

#### 采购与质量

```text
采购订单 → IQC 门控 → 质检判定 pass → 入库单 pending
        → 入库确认 → 库存台账 + 事务流水 → 可追溯
```

每一步都有 `order_id / biz_type / biz_id / barcode_inputs` 等溯源线索，避免“只改状态、没有源头”的断链。

### 7.5 WMS / MES / QMS 深化

系统通过优化能力中心统一承载制造业深化能力：

- WMS：仓库、库位、批次、库存明细账、事务流水、预留、盘点、FEFO、ABC、安全库存；
- MES：工艺路线、工序、报工、外协、成本分摊、机台、班次、不良品；
- QMS：FAI / IPQC / OQC、NCR / CAPA、放行门控；
- 计划：MRP 多层级、BOM、替代料、批量规则、倒排、齐套检查、ATP；
- 质量分析：SPC Nelson 八大判异规则、Cp / Cpk；
- AI 安全：工具权限校验、高风险人工确认、AI 调用审计。

---

## 8. AI 助理

### 8.1 三种运行模式

| 模式 | 说明 |
| --- | --- |
| 本地规则引擎 | 未配置外部模型时的默认离线运行模式，保证系统开箱可跑 |
| OpenAI 兼容 / 火山方舟 Responses | 由 ERP 后端通过 Function Calling 调用工具，支持 `web_search` 内置工具 |
| Dify | Dify 应用负责意图、知识库与工作流编排，ERP 负责入口、鉴权、会话与日志 |

ERP 自有 AI 助理接口请求体严格使用：

```json
{ "text": "查询 P001 库存" }
```

旧的 `message` 字段已移除。

### 8.2 工具调用解耦

AI 不直接调用业务 REST 接口，而是面向统一工具协议：

```text
用户消息
  → AgentOrchestrator
  → 读取用户模型配置
  → 模型返回 tool_calls
  → AgentToolRegistry.invoke(tool, arguments, confirm)
  → DomainService / HardwareService / PipelineService
  → 结果回填模型，生成自然语言回答
```

工具目录包含 14 个基础工具，例如：

- `query_stock`
- `list_customers`
- `list_products`
- `query_orders`
- `create_sales_order`
- `create_workorder`
- `complete_workorder`
- `purchase_receive`
- `hardware_scan`
- `analytics_overview`
- `pipeline_list`

高风险工具必须 `confirm=true` 才执行，且写入审计。

### 8.3 配置与日志

- 配置字段精简：移除温度、token 数、系统提示词、是否启用。
- 每位用户只有一条 active 配置，新配置保存后旧配置失效。
- API Key 回显脱敏，避免掩码覆盖真实密钥。
- 会话与消息落库，支持历史查询。
- 每次调用通过 SSE 推送 `llm_log`，异常时推送 `llm_fallback`。

---

## 9. Dify 与知识库

### 9.1 Dify 工作流

系统提供 Chatflow DSL，导入 Dify 后可形成三类分支：

```text
用户输入
  → 问题分类器：业务查询 / 知识库问答 / 写操作
  ├─ 业务查询 → LLM 抽取参数 → Code 白名单校验 → HTTP 只读接口 → LLM 汇总 → Answer
  ├─ 知识库问答 → 知识检索 → LLM 基于资料回答 → Answer
  └─ 写操作 → 提示暂未开放，阻止进入 HTTP 节点
```

安全边界：

- 第一批只开放只读查询接口；
- 写接口需要走 ERP 侧 `AgentToolRegistry` 的确认门控；
- Code 节点做白名单校验，模型输出非法 api 也会被拦截。

### 9.2 知识库

| 文档 | 用途 |
| --- | --- |
| ERP 四大模块知识库（换行分块版） | 产品、销售、库存、生产专业知识，逐行分块，便于 Dify 检索 |
| 车灯制造行业知识库（换行分块版） | 汽车车灯行业术语、工艺、质量与制造常识 |
| 人类阅读版知识库 | 保留章节与表格，适合人直接阅读 |

分块方式采用“每行一个自包含知识块”，行首带 KB 编号、domain、doc_type，便于引用与审计。

---

## 10. 小程序与二维码

### 10.1 二维码码制

统一格式：

```text
EAI:<TYPE>:<ID>[:<EXTRA>]
```

支持类型：

- `PO` 采购订单
- `IQC / IPQC / FAI / OQC / LOT` 检验批
- `WO` 生产工单
- `ITEM` 物料
- `LOC` 库位
- `SO` 销售订单
- `INS` 质检单
- `INB` 入库单
- `LOG` 物流单
- `MISS` 物料领用单

同时兼容旧扫码枪条码 `产品ID|数量|方向[|批次]`。

### 10.2 扫码闭环

```text
小程序扫码 / Web 打开二维码
  → /scan/resolve 解析
  → 按类型进入作业表单
  → 门控校验（IQC / IPQC / OQC / 齐套）
  → 执行业务动作
  → 写扫码流水 + 单据状态 + 库存/质量联动
  → /scan/trace 全流程追溯
```

### 10.3 四类单据状态更新

质检单、入库单、物流单、物料领用单均支持扫码完成状态更新：

- 详情抽屉展示二维码、业务码与“打开链接”；
- 二维码直达对应单据页面并自动打开详情；
- 目标状态必选；
- 质检、入库、领用数量默认填充剩余可处理量，且必须大于 0；
- 物流单可留空数量，按状态机推进。

二维码示例：

```text
http://192.168.0.107:5175/#/inventory-inspections?open=INS001&code=EAI%3AINS%3AINS001
```

地址前缀由 `qrcode.base-url` 配置，生产环境替换为企业域名即可。

---

## 11. 飞书等外部渠道

### 11.1 飞书连接器

基于 `com.larksuite.oapi:oapi-sdk:2.8.3` 长连接模式：

- 订阅 `im.message.receive_v1`；
- 支持单聊与群聊；
- `message_id` 幂等落库，重复推送不重复处理；
- 发布 `feishu.message.received` / `feishu.message.forwarded` 事件；
- 默认原样转发飞书消息 `content` 给 AI 助理；
- 收到消息先回“收到，正在思考”，AI 结果返回后再回复用户；
- 群聊用 `reply`，单聊用 `create`；
- 过滤机器人自身消息，避免回复循环；
- 按 `feishu.agent-user-id` 解析真实 ERP 用户，不再使用硬编码管理员身份；
- 群聊会话按发送人隔离，待确认计划与 Dify 会话按 ERP 用户隔离。

飞书 `content` 必须使用合法 JSON 字符串。系统已改为 Jackson 序列化 `{"text": text}`，解决换行、引号、反斜杠导致的 `230001 / content is not a string in json format`。

### 11.2 外部渠道矩阵

| 渠道 | 进入方式 | 主要用途 |
| --- | --- | --- |
| Web 前端 | 浏览器 | 全业务操作、AI 助理、数字孪生工厂 |
| 微信小程序 | 微信扫码 / 手动输入码 | 移动作业、二维码标签、追溯 |
| 飞书机器人 | 单聊 / 群聊 @机器人 | 自然语言问答、AI 助理触达 |
| Dify 应用 | WebApp / API | 意图识别、知识库问答、业务只读查询 |
| 二维码 / 扫码枪 | 标签 / 单据详情 | 采购、质量、生产、单据状态更新 |

---

## 12. 数字孪生工厂

### 12.1 从仿真场景到数字孪生看板

数字孪生工厂由前端仿真场景升级为业务数据驱动的可视化看板：

| 能力 | 当前实现 |
| --- | --- |
| 设备状态色 | 在线绿、运行蓝、离线灰、告警红 + 告警脉冲 |
| 动画驱动 | 有采集设备的产线按当前工单驱动，离线设备停转 |
| 数据源 | `/factory/twin` 聚合产线、工位、设备、传感器、告警、产量、OEE |
| 数据面板 | KPI、产量对比、状态分布、OEE 拆解、告警列表 |
| 交互 | 工位下钻，查看设备、实时读数、当前工单、告警 |
| 实时性 | 5 秒轮询 + 历史事件时间轴回放 |

### 12.2 可复用仿真组件库

```text
src/components/simulation/
├── StationModels.tsx     # 10 类工位模型与动画
├── LineSimulation.tsx    # 单产线：工位、传送带、WIP 物料流
├── FactoryScene.tsx      # 灯光、网格、多产线场景
└── SimulationCanvas.tsx  # 统一入口：播放、速度、视角、信息卡
```

同一套组件用于两个位置：

1. 流水线编排弹窗内嵌 3D 预览；
2. 独立 `factory.html` 多产线并行展示。

### 12.3 OEE 口径

```text
时间开动率 = 在线设备数 / 总设备数
性能开动率 = 今日产量 / 今日计划（无计划但有在制任务时按 85%）
合格品率   = 当前按 100%（预留接入 QMS）
OEE        = 三者乘积
```

> 当前是基于业务数据的数字孪生看板，不是完整工业级实时仿真平台。后续可扩展传感器时序库、WebSocket 推送、QMS 合格率接入与按时间点重算快照。

---

## 13. 启动与访问

### 13.1 前置条件

- JDK 1.8
- Maven
- MySQL 8
- Node.js 18+
- 微信开发者工具（可选，用于小程序预览）
- Dify 实例（可选，用于工作流与知识库问答）
- 飞书自建应用（可选，用于飞书渠道接入）

### 13.2 后端

```bash
cd ai-native-erp-java
mvn -q -DskipTests compile
mvn spring-boot:run
```

默认端口：`8766`。  
数据库：`ai_native_erp`，连接信息在 `src/main/resources/application.properties` 配置。  
表结构由 `src/main/resources/db/schema.sql` 初始化 / 升级。

### 13.3 前端

```bash
cd ai-native-erp-web
npm install --legacy-peer-deps
npm run dev:lan
```

推荐演示端口：`5175`（局域网已放行）。  
本地也可以 `npm run dev` 使用 `5173`。

### 13.4 小程序

1. 用微信开发者工具导入 `ai-native-erp-miniapp`；
2. 在 `utils/config.js` 或“我的 → 服务地址”配置后端地址；
3. 真机预览勾选“不校验合法域名”；
4. 正式发布需 HTTPS 与合法域名配置。

### 13.5 Dify

1. 导入 `ai-native-erp-java/docs/dify/erp_business_query_chatflow.yml`；
2. 配置 4 个模型节点；
3. 上传换行分块知识库文档；
4. 替换知识检索节点的 `dataset_ids`；
5. 配置 `ERP_API_BASE_URL` 与长期密钥 `ERP_API_KEY`（从后端 `data/dify-api-key.txt` 获取，或用管理员令牌调用 `/api/v1/system/api-keys` 签发；不要用会过期的登录令牌）；
6. 发布应用。

### 13.6 飞书

1. 创建企业自建应用，获取 App ID / App Secret；
2. 开通 `im:message` 与 `im:message:send_as_bot`；
3. 事件订阅选择“长连接”，添加 `im.message.receive_v1`；
4. 设置环境变量 `FEISHU_APP_ID` / `FEISHU_APP_SECRET`，不要写入配置文件；
5. 配置 `feishu.agent-user-id` 为真实 ERP 用户 ID 或用户名；
6. 重启后端，携带令牌查看 `/api/v1/feishu/status`。

> `application.properties` 仅保留 `${FEISHU_APP_ID:}` / `${FEISHU_APP_SECRET:}` 占位，公开仓库前不要回填真实密钥。若状态为 `failed` 且 `last_error=app_id or app_secret is invalid`，说明密钥已被轮换或填写错误，需要在飞书开放平台确认后重新注入环境变量。

---

## 14. 验收记录

| 验收脚本 | 结果 | 覆盖 |
| --- | --- | --- |
| `verify_50_rounds.py` | PASS=17 / FAIL=0 | 优化能力 |
| `verify_p0_gates.py` | PASS=9 / FAIL=0 | 齐套、ATP、QMS、AI 权限门控 |
| `verify_v3.py` | PASS=37 / FAIL=0 | v3 核心回归 |
| `verify_round2_correction.py` / `verify_round3_correction.py` / `verify_round4_correction.py` | PASS=11 / 15 / 28 | 三轮业务纠错 |
| `verify_scan_documents.py` | PASS=26 / FAIL=0 | text 格式、四类单据扫码更新 |
| `verify_qr_deeplink.py` | PASS=22 / FAIL=0 | 二维码直达单据页 |
| `verify_outbound_chain.py` | PASS=15 / FAIL=0 | 出库单与库存流水溯源 |
| `verify_pipeline_product_compat.py` | PASS=16 / FAIL=0 | 产线产品兼容校验 |
| `verify_schedule_plan_hours.py` | PASS=18 / FAIL=0 | 小时级排产与拖拽改期 |
| `verify_feishu_reply.py` | PASS=18 / FAIL=0 | 飞书双向回复 |
| `FeishuReplyClientContentTest` | 通过 | content JSON 转义 |
| `verify_factory_twin.py` | PASS=15 / FAIL=0 | 数字孪生快照、OEE、事件回放 |
| `verify_interaction_round3.py` / `verify_interaction_round4.py` / `verify_interaction_round5.py` | PASS=21 / 13 / 10 | 交互纠错 |
| `verify_production_copy.py` | PASS=7 / FAIL=0 | 页面生产化文案 |

前端 `npm run typecheck` / `npm run build` 通过，后端 JDK 1.8 编译通过。构建仍有 antd / three 大 chunk 警告，不影响运行。

---

## 15. 已知边界与后续方向

- 小程序代码已完成并预览，但未执行正式发布；真机需要配置合法域名或关闭域名校验。
- Dify 模型节点默认留空，需要按实际 Dify 工作区配置。
- 飞书真实消息联调需要有效应用凭据、事件订阅和真实 ERP 用户身份；若 `status=failed` 且 `last_error=app_id or app_secret is invalid`，需重新注入有效密钥。
- 数字孪生当前以业务聚合与事件回放为主，尚未接入时序数据库与 WebSocket 推送。
- 造价分析页面使用内置标准视图与本地计算逻辑，尚未接入真实图像识别服务。
- 公开 GitHub 前必须清理配置中的密钥、数据库密码、本机 IP 等敏感信息。

后续可继续深化：

1. 传感器读数时序化与 OEE 小时 / 班次趋势；
2. QMS 合格率接入 OEE 质量因子；
3. 回放从事件时间轴升级为按时间点重算孪生快照；
4. WebSocket / SSE 替代轮询；
5. Dify 受控写接口与 ERP 确认门控打通；
6. 小程序正式发布与真机验收。

---

## 16. 文档索引

- [演示步骤与讲解稿](DEMO_GUIDE.md)
- [接口定义](../ai-native-erp-java/docs/openapi.yaml)
- [AI 助理工具调用方案](../ai-native-erp-java/docs/AI助理工具调用方案_v4.md)
- [50 轮优化路线图](../ai-native-erp-java/docs/50轮优化路线图.md)
- [数字孪生工厂接入说明](../ai-native-erp-java/docs/数字孪生工厂_接入说明.md)
- [3D 仿真组件说明](../ai-native-erp-java/docs/流水线3D仿真组件说明.md)
- [二维码 + 小程序接入说明](../ai-native-erp-java/docs/二维码扫码全流程_小程序接入说明.md)
- [飞书连接器接入说明](../ai-native-erp-java/docs/飞书连接器接入说明.md)
- [Dify 工作流导入说明](../ai-native-erp-java/docs/dify/Dify工作流导入说明.md)
- [Dify 配置说明](../ai-native-erp-java/docs/dify/AI助理接入Dify配置说明.md)
