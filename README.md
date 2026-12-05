# AI Native ERP · 制造业一体化智能运营系统

> 面向制造业的一体化 ERP / MES / WMS / QMS 系统，示例行业为汽车车灯制造。系统把销售、采购、生产、质量、库存、财务与 AI 助理、Dify 工作流、知识库、飞书、小程序、二维码、数字孪生工厂连接到同一条可追溯业务链上。前端页面已按生产系统口径组织，不使用演示态文案。

---

## 为什么值得看

- **完整可运行**：前端、后端、数据库、权限、状态机、业务联动和验收脚本均可运行。
- **业务可追溯**：销售、采购、质检、入库、领用、出库、物流、财务动作都有状态机与上下游单据。
- **AI 安全调用业务**：支持本地规则引擎、OpenAI 兼容 / 火山方舟 Responses、Dify 三类协议；AI 通过统一工具协议调用 ERP 能力，高风险动作需二次确认。
- **外部渠道打通**：飞书机器人可监听消息、即时回执并回复 AI 结果；微信小程序和二维码贯穿采购、质量、生产、单据状态更新。
- **知识可问答**：Dify 工作流区分业务查询 / 知识库问答 / 写操作拦截；提供 ERP 四大模块知识库与车灯制造行业知识库。
- **工厂可看见**：3D 场景升级为业务数据驱动的数字孪生工厂，展示设备状态、传感器读数、告警、工单、产量与 OEE。
- **权限可落地**：RBAC 权限码、数据范围、用户级 AI 配置、飞书身份解析与会话隔离均已实现。

---

## 快速导航

| 文档 | 说明 |
| --- | --- |
| [产品介绍](docs/PRODUCT_INTRO.md) | 面向 GitHub 浏览者的完整产品介绍，覆盖架构、模块、技术栈、启动方式与验证记录 |
| [演示步骤与讲解稿](docs/DEMO_GUIDE.md) | 面向现场演示的分步骤脚本，覆盖前端业务、AI 助理、Dify、知识库、飞书、扫码、小程序、数字孪生工厂 |
| [接口定义](ai-native-erp-java/docs/openapi.yaml) | v1 API 契约 |
| [优化能力路线图](ai-native-erp-java/docs/50轮优化路线图.md) | 制造业能力深化清单 |
| [数字孪生工厂说明](ai-native-erp-java/docs/数字孪生工厂_接入说明.md) | 3D 工厂到数字孪生的改造细节 |
| [二维码 + 小程序接入说明](ai-native-erp-java/docs/二维码扫码全流程_小程序接入说明.md) | 扫码全流程、二维码码制与小程序接入 |
| [飞书连接器接入说明](ai-native-erp-java/docs/飞书连接器接入说明.md) | 飞书长连接、原样转发、身份解析与双向回复 |
| [Dify 配置说明](ai-native-erp-java/docs/dify/AI助理接入Dify配置说明.md) | AI 助理切换 Dify 的配置方式 |

---

## 一张图看懂

```mermaid
flowchart LR
  Web[React Web 前端] --> API[Spring Boot v1 API]
  Factory[数字孪生工厂] --> API
  Mini[微信小程序 / 二维码] --> API
  Feishu[飞书机器人] --> API
  Dify[Dify Chatflow / Workflow] --> API

  API --> Domain[ERP / MES / WMS / QMS 领域服务]
  API --> Agent[AI 助理与工具注册中心]
  Domain --> DB[(MySQL)]
  Agent --> LLM[本地规则引擎 / OpenAI / Ark / Dify]
  Agent --> Dify
  Dify --> KB[(知识库)]
  Domain --> Events[事件总线 / 审计 / 扫码流水]
```

---

## 工程目录

```text
.
├── ai-native-erp-java/       # Spring Boot 2.7 + Java 8 后端、数据库脚本、验收脚本、Docs
├── ai-native-erp-web/        # React 18 + Vite + TypeScript + Ant Design、数字孪生工厂
├── ai-native-erp-miniapp/    # 原生微信小程序：扫码作业、二维码标签、追溯
└── docs/                     # 产品介绍与现场演示步骤
```

---

## 本地启动（摘要）

> 完整步骤见 [产品介绍](docs/PRODUCT_INTRO.md) 和 [演示步骤](docs/DEMO_GUIDE.md)。公开仓库请务必把配置里的密钥替换为占位符或环境变量。

```bash
# 1. 后端：8766
cd ai-native-erp-java
mvn -q -DskipTests compile
mvn spring-boot:run

# 2. 前端：5175（局域网访问端口）
cd ai-native-erp-web
npm install --legacy-peer-deps
npm run dev:lan

# 3. 小程序：用微信开发者工具导入 ai-native-erp-miniapp
# 4. Dify：导入 erp_business_query_chatflow.yml，配置模型与知识库数据集
# 5. 飞书：设置 FEISHU_APP_ID / FEISHU_APP_SECRET，事件订阅选择长连接
```

### 初始账号

| 角色 | 账号 | 密码 |
| --- | --- | --- |
| 系统管理员 | `admin` | `Admin@123` |
| 销售经理 | `manager` | `Manager@123` |
| 销售员 | `sales1` | `Sales@123` |

登录页不再展示账号提示，也不再预填账号密码；以上为数据库初始化种子账号，实际使用前请以数据库为准。

---

## 最新能力基线

- 页面文案按生产系统口径组织：数字孪生工厂、优化能力中心、执行业务联动、本地规则引擎等。
- 排产计划默认 7 天、小时级显示，支持甘特拖拽改期与同产线多排期泳道。
- 单据操作统一收敛到详情抽屉，终态单据不显示更新入口。
- 二维码直达单据详情并自动打开，四类单据支持状态更新；数量默认取剩余可处理量。
- 飞书消息按 ERP 用户身份解析，会话、待确认计划与 Dify 会话均按用户隔离。
- 数字孪生工厂支持设备状态色、告警、OEE、工位下钻与历史事件回放高亮。
- API 无权限直接访问会返回 403 页面；前端菜单与 URL 访问使用同一权限口径。

---

## 验证状态

| 项目 | 结果 |
| --- | --- |
| 50 轮优化能力 | PASS=17 / FAIL=0 |
| P0 门控 | PASS=9 / FAIL=0 |
| v3 核心回归 | PASS=37 / FAIL=0 |
| 第二/三/四轮纠错 | PASS=11 / 15 / 28 |
| 四类单据扫码更新 | PASS=26 / FAIL=0 |
| 二维码直达单据页 | PASS=22 / FAIL=0 |
| 出库单与溯源链路 | PASS=15 / FAIL=0 |
| 产线产品兼容 | PASS=16 / FAIL=0 |
| 排产小时级与拖拽 | PASS=18 / FAIL=0 |
| 数字孪生工厂 | PASS=15 / FAIL=0 |
| 交互纠错第 3/4/5 轮 | PASS=21 / 13 / 10 |
| 生产化文案验收 | PASS=7 / FAIL=0 |
| 飞书回复 Mock | PASS=18 / FAIL=0 |
| 飞书回复 content JSON 单元测试 | 通过 |
| 前端 typecheck / build | 通过 |
| 后端 JDK 1.8 编译 | 通过 |

---

## 发布前安全提醒

仓库中如存在本地联调用的 `app-id`、`app-secret`、数据库密码、本机 IP 等配置，公开到 GitHub 前请：

1. 立即替换为占位符或环境变量；
2. 在飞书开放平台轮换已暴露密钥；
3. 将敏感配置迁移到环境变量或本地未跟踪配置；
4. 重新检查 `application.properties`、Dify 环境变量、前端配置与小程序配置；
5. 确认飞书连接器状态为 `running` 且 `last_error` 为空后再对外演示。
