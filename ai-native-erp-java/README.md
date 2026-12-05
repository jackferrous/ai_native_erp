# AI 原生企业系统 · Java 版

以 **Agent 为一等公民** 的 AI Native 企业系统：Java 8 + Spring Boot 2.7 + Maven，8 大领域模块 + 硬件接入 + 流水线管理 + 数据飞轮。

## 快速启动

```bash
cd ai-native-erp-java
mvn -o -q spring-boot:run
# 浏览器打开 http://127.0.0.1:8766
```

> 环境要求：JDK 8 + Maven 3.6+。`mvn -o` 离线运行（依赖已在本地仓库）。
> 当前配置 `erp.store.type=mysql`，连接 `127.0.0.1:3306/ai_native_erp`（密码见 `application.properties`）。**库不存在时会自动创建**，启动自动建 33 张表并注入种子数据。
> 切换到零依赖演示：`--erp.store.type=file`（使用 `data/erp.json`）。

## v2.0.0 业务扩展

在原 8 模块基础上新增 10 张业务表与跨模块联动：

- **产品-产线多对多**：产品可关联多条产线，新建产品必须关联产线；产品带规格/BOM/阶梯报价/说明。
- **生产联动**：完工按 BOM 扣生产资料库存并生成成品入库单。
- **销售**：价格/规格从生产模块产品主数据取值（命中阶梯报价）；销售订单可创建客服工单（投诉/退款/质量）。
- **库存**：分类（生产资料/半成品/成品/报废）、采购到货先质检后入库（入库单关联质检单）、物流单关联销售/采购单。
- **采购**：分类管理（生产资料/办公耗材/服务费）；生产资料采购联动库存并生成借贷分录。
- **财务**：销售/采购自动同步复式借贷分录（借贷平衡）。
- **人事/客服**：角色权限预留、工单类型管理。
- **AI**：模型配置预留（provider/model/base_url/api_key），对话实时渲染库存等结构化数据。
- 验证：`python scripts/verify_v2.py`（18/18 PASS）；详见 `数据库设计_MySQL.md` 与 `接口文档_API_v1.md` 第 8 章。

## 启用 MySQL（可选）

```bash
# 已有 MySQL：先建库
mysql -uroot -p -e "CREATE DATABASE IF NOT EXISTS ai_native_erp DEFAULT CHARACTER SET utf8mb4;"
# 或使用 docker compose up -d（映射宿主机 3307）
```

在 `application.properties` 打开 `spring.datasource.*` 注释并填好账号密码，
设置 `erp.store.type=mysql`，启动后自动执行 `db/schema.sql` 建表并注入种子数据。
表结构、映射规则与验证结果见 `数据库设计_MySQL.md`。

## 控制台菜单

| 分组 | 菜单 | 说明 |
|---|---|---|
| 系统 | 总览 | 统计、联动拓扑、事件流、验收 |
| 系统 | **AI 助理** | Agent 对话：意图→计划→确认门控→trace 回放 |
| 业务模块 | 销售 / 生产 / 库存 / 采购 / 财务 / 人事 / 客服 | 各模块数据、上下游联动、相关事件 |
| **AI Native** | **硬件接入** | 扫码机/传感器：扫码出入库、传感器采样告警 |
| **AI Native** | **流水线管理** | 自定义流水线、3D 组件组装 |
| **AI Native** | **数据飞轮** | 生产/销售/物流多维统计看板 |
| 运维 | 事件流 | 事件存储、Saga、死信队列 |

生产菜单页提供「3D 工厂」「物料库」两个独立窗口入口（Three.js 真 3D，内置 vendor）。

## AI Native 用法

在 AI 助理对话框直接用自然语言下达指令，Agent 会自动识别意图并编排跨模块动作：

```
给 C001 下单 300 套 L5     → 生成 3 步计划（查库存/下单/事件级联），高风险需确认
确认                        → 通过确认门控，真正写库并触发事件级联
查看库存                    → 低风险，直接执行
扫码入库 P001|50|in         → 扫码触发库存入库 + 飞轮记录
传感器监测                  → 采样所有传感器，超限告警
查看数据飞轮                → 多维统计
```

高风险动作（下单/退货/采购/完工）会先出计划并等待确认；每次交互生成 `request_id`，trace 可点击查看并在 `GET /api/agent/trace?requestId=` 回放。

## 验收

点总览页「一键跑完整联动剧本」，验证 9 项检查：

- 签单 → 库存预留 → 生产工单 → 采购补料 → 扫码入库 → 传感器采样 → 完工入库 → 财务回款 → 飞轮统计

也可直接调用：

```bash
curl -X POST http://127.0.0.1:8766/api/scenario/run
```

## 核心设计

- **Agent 层**（`agent/`）：IntentParser（自然语言→Intent）、AgentOrchestrator（计划/工具分发/确认门控/trace）
- **事件总线**（`event/`）：发布即落 outbox、幂等消费、失败重试 3 次进死信、多轮投递到清空
- **硬件层**（`hardware/`）：DeviceAdapter 抽象，ScannerAdapter / SensorAdapter，mock 与真实协议可切换
- **流水线层**（`pipeline/`）：自定义工位/工序 + 3D 组件组装布局（JSON）
- **飞轮层**（`analytics/`）：生产/销售/物流数据沉淀与多维统计
- **持久化**（`infra/`）：`RecordStore` 统一接口 + MySQL 22 张业务表（强类型列 + JSON 扩展列）/ JSON 快照双模实现，reset 后自动重新注入种子数据

详细架构见 `../AI原生企业系统_架构V3.md`。

## 目录结构

```
src/main/java/com/ainative/erp/
├── ErpApplication.java      # 启动类
├── common/                  # 统一响应/异常/ID工具
├── config/                  # 事件处理器注册
├── infra/                   # MySQL/JSON 双模仓储、表映射、种子数据
├── event/                   # 事件总线
├── agent/                   # 【AI Native 核心】意图/编排/工具
├── domain/                  # 8大领域服务/剧本
├── hardware/                # 硬件接入
├── pipeline/                # 流水线管理
├── analytics/               # 数据飞轮
└── api/                     # REST控制器/异常处理
src/main/resources/static/   # 控制台前端 + 3D工厂 + 物料库
src/main/resources/db/       # MySQL 建表脚本 schema.sql
docker-compose.yml           # 一键启动 MySQL 8
数据库设计_MySQL.md          # 表结构、映射与验证记录
```

## 从 Python 版迁移的说明

- Python 版在 `../ai-native-erp/`，Java 版是其 AI Native 重构，端口同为 8766（请确保只启动一个）
- 业务能力、事件联动、Saga 补偿逻辑已迁移；新增 Agent 层、硬件层、流水线层、飞轮层
- 数据从 SQLite → JSON 快照 → MySQL 双模；业务层只依赖 `RecordStore`，切换存储无需改业务代码

## 前后端分离（v1 API）

- 后端只提供接口：`/api/v1/**` 为正式 API（统一 envelope、错误码、分页、`request_id`、CORS）；旧 `/api/**` 保留兼容。
- AI 对话推荐 `POST /api/v1/agent/chat/stream`（SSE：`run_start / intent_parsed / plan / gate / tool_start / tool_end / done / error`），同步 `/api/v1/agent/chat` 兜底。
- 接口文档：`接口文档_API_v1.md`（人类可读）、`docs/openapi.yaml`（OpenAPI 3.0.3，47 个路径）。
- 独立前端在 `../ai-native-erp-web/`：React 18 + Vite + TypeScript + Ant Design 5 + Ant Design X，开发端口 5173，Vite 代理 `/api` → 8766。
- 3D 工厂仍由本服务托管静态页 `/factory.html`，前端新窗口打开。
