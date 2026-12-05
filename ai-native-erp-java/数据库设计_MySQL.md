# AI Native ERP · MySQL 数据库设计与实现

## 一、总体设计

### 1.1 存储模式

系统支持三种模式，由 `application.properties` 中的 `erp.store.type` 控制：

| 模式 | 行为 | 适用场景 |
|---|---|---|
| `auto`（默认） | 检测到可用的 `spring.datasource.url` 时用 MySQL，否则自动降级为 JSON 快照 | 开箱演示 + 平滑升级 |
| `mysql` | 强制 MySQL，连接失败直接启动失败 | 生产 / 验收环境 |
| `file` | 强制 JSON 文件快照（`data/erp.json`） | 无数据库环境演示 |

两种存储实现同一个 `RecordStore` 接口，领域层代码完全不感知底层存储。

### 1.2 建模约定

1. **物理表统一 `erp_` 前缀**，共 32 张业务表 + 1 张脚本版本表（v1 的 22 张 + v2 新增 10 张）。
2. **强类型列 + JSON 扩展列**：高频查询/统计字段（客户、金额、数量、状态、时间）落强类型列；嵌套结构（订单明细 `items`、规格 `specs`、事件载荷 `payload`、飞轮指标 `metrics`、Agent 轨迹 `steps`、3D 流水线布局 `stations/components/layout`）落在 `extra JSON`。读取时由 `MysqlStore` 自动展开成顶层字段，因此上层 Map 结构不变。
3. **金额统一 `BIGINT`（单位：分）**，避免浮点误差。
4. **时间统一 `DATETIME(3)`**，Java 侧负责 ISO 字符串 ↔ `LocalDateTime` 转换。
5. **不建物理外键**：跨模块联动通过领域事件 + 幂等消费完成（DDD 限界上下文不共享 FK）。
6. **幂等键唯一约束**：`erp_processed_events.event_key`（`event_id:consumer`）为主键，防止事件重复消费。
7. **全部 DDL 为 `CREATE TABLE IF NOT EXISTS`**，应用启动时由 `MysqlStore` 自动执行，可重复启动。

### 1.3 表清单

| 域 | 物理表 | 逻辑表（Java） | 主键 | 关键索引 |
|---|---|---|---|---|
| 版本 | `erp_schema_meta` | — | `schema_version` | — |
| 主数据 | `erp_customers` | customers | `customer_id` | industry / level / wecom_userid |
| 主数据 | `erp_products` | products | `product_id` | category |
| 库存 | `erp_stock` | stock | `stock_id`(AUTO) | UNIQUE(product_id, warehouse) |
| 库存 | `erp_stock_movements` | stock_movements | `movement_id` | product_id / order_id / occurred_at |
| 销售 | `erp_sales_orders` | sales_orders | `order_id` | customer_id / status / created_at |
| 生产 | `erp_work_orders` | work_orders | `workorder_id` | order_id / product_id / status / pipeline_id |
| 采购 | `erp_purchase_orders` | purchase_orders | `purchase_id` | product_id / status |
| 财务 | `erp_ars` | ars | `ar_id` | order_id / status |
| 财务 | `erp_aps` | aps | `ap_id` | purchase_id / status |
| 人事 | `erp_employees` | employees | `employee_id` | dept |
| 客服 | `erp_tickets` | tickets | `ticket_id` | customer_id / status |
| 客服 | `erp_returns` | returns | `return_id` | order_id |
| 事件 | `erp_events` | events | `event_id` | (event_type, status) / occurred_at |
| 事件 | `erp_processed_events` | processed_events | `event_key` | consumer |
| 事件 | `erp_dead_letters` | dead_letters | `dead_id`(AUTO) | event_id / consumer |
| 事件 | `erp_sagas` | sagas | `saga_id` | kind / status |
| 运维 | `erp_tasks` | tasks | `task_id` | status / due_at |
| 流水线 | `erp_pipelines` | pipelines | `pipeline_id` | status |
| 硬件 | `erp_devices` | devices | `device_id` | type / status / station |
| 硬件 | `erp_device_events` | device_events | `event_id` | device_id / device_type / occurred_at |
| 飞轮 | `erp_flywheel` | flywheel | `id` | kind / ref_id / occurred_at |
| Agent | `erp_agent_traces` | agent_traces | `request_id` | plan_id / intent / status / created_at |

完整字段、长度、注释与索引见 `src/main/resources/db/schema.sql`。

### 1.4 典型字段映射示例

| 表 | Java Map 字段 | MySQL 列 | 类型 | 说明 |
|---|---|---|---|---|
| stock_movements | `before` / `after` | `qty_before` / `qty_after` | INT | 避开 SQL 保留字 |
| processed_events | `key` | `event_key` | VARCHAR(255) | 幂等主键 |
| dead_letters | `at` | `occurred_at` | DATETIME(3) | 统一时间列命名 |
| device_events | `at` | `occurred_at` | DATETIME(3) | 同上 |
| flywheel | `recorded_at` | `occurred_at` | DATETIME(3) | 同上 |
| sales_orders | `items` | `extra` → `$.items` | JSON | 订单行快照 |
| events | `payload` | `payload` | JSON | 事件载荷独立列，便于 SQL 检索 |
| agent_traces | `slots` / `steps` | `slots` / `steps` | JSON | 决策链可回放 |

## 二、数据库操作代码

| 文件 | 职责 |
|---|---|
| `infra/RecordStore.java` | 统一仓储接口：rows / find / insert / upsert / remove / replaceAll / reset / flush / snapshot |
| `infra/TableSpec.java` | 单表列元数据：逻辑字段 ↔ 物理列 ↔ 类型（STRING/NUMBER/DATETIME/DATE/JSON） |
| `infra/TableSpecs.java` | 22 张逻辑表的列映射注册表；未声明字段自动归入 `extra` JSON |
| `infra/MysqlStore.java` | JdbcTemplate 实现：自动建表、SQL 生成、JSON 双向展开、事务化 reset/replaceAll、脏行回写 |
| `infra/TrackableMap.java` | 行对象脏标记；保持原 JsonStore「改 Map 后 flush 落盘」的语义 |
| `infra/JsonStore.java` | 原文件快照实现，改为实现 `RecordStore`，零依赖降级使用 |
| `config/StoreConfig.java` | 按配置条件创建 Hikari 数据源，并在 auto/mysql/file 三模式间选择实现 |

关键实现点：

```java
// 强类型列 + extra JSON 的写入
INSERT INTO `erp_sales_orders` (`order_id`,`customer_id`,...,`extra`)
VALUES (?,?,...,?) ON DUPLICATE KEY UPDATE `company`=VALUES(`company`), ...

// 未声明字段从 extra 展开回 Map（上层无需改动）
String expr = "JSON_UNQUOTE(JSON_EXTRACT(extra, '$.\"product_id\"'))";
```

`flush()` 会把 `rows()` / `find()` 返回对象上的修改统一 upsert 回库，因此
`DomainService.inventory()` 中直接 `row.put("on_hand", ...)` 这类原有写法在 MySQL 下同样有效。

## 三、启用 MySQL

### 3.1 已有 MySQL 实例

```sql
CREATE DATABASE IF NOT EXISTS ai_native_erp
  DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci;
```

在 `application.properties` 打开注释：

```properties
erp.store.type=mysql
spring.datasource.url=jdbc:mysql://127.0.0.1:3306/ai_native_erp?useUnicode=true&characterEncoding=utf8&serverTimezone=Asia/Shanghai&connectTimeout=3000&useSSL=false&allowPublicKeyRetrieval=true
spring.datasource.username=root
spring.datasource.password=你的密码
spring.datasource.driver-class-name=com.mysql.cj.jdbc.Driver
```

启动应用即自动执行 `db/schema.sql` 建表并注入种子数据：

```bash
mvn -o -q spring-boot:run
```

### 3.2 Docker（可选）

```bash
docker compose up -d
```

默认映射宿主机 3307 → 容器 3306，账号 `root/root` 或 `erp/erp123`，库 `ai_native_erp`。
若本机 3307 已占用，修改 `docker-compose.yml` 的端口映射与连接 URL。

## 四、验证结果

在 MySQL 8.0.20 临时实例上完成的端到端验证：

- `mvn -o -q -DskipTests compile` 通过；应用以 `erp.store.type=mysql` 启动，自动执行 24 条 DDL（22 张业务表 + 版本表 + 版本记录）。
- `POST /api/scenario/run`：**9/9 检查全部 PASS**（签单 → 库存预留 → 生产工单 → 采购补料 → 扫码入库 → 传感器采样 → 完工入库 → 财务回款 → 飞轮统计）。
- `GET /api/state` 返回 22 张逻辑表数据；订单明细 `items`、飞轮 `metrics` 等嵌套结构正确展开。
- `GET /api/analytics/overview`：销售额 76500 分、生产 300 套、物流 200 件，与剧本预期一致。
- Agent 高风险下单生成确认门控，`request_id` 对应 trace 状态 `waiting`，可回放。
- 原生 JDBC 直接查询物理表：`erp_sales_orders=1`、`erp_stock=4`、`erp_events=6~8`（传感器模拟值随机决定是否告警）、`erp_flywheel=3`、`erp_agent_traces=1`；`JSON_LENGTH(extra,'$.items')=1`。
- 切回 `erp.store.type=file` 后同样 9/9 PASS，两种存储实现行为一致。

---

## 五、v2.0.0 扩展表（多模块业务联动）

v2 在原 22 张表基础上新增 10 张业务表，并将若干已有表补充字段，全部 DDL 仍为 `CREATE TABLE IF NOT EXISTS`，启动自动建表/升级。表版本记录见 `erp_schema_meta` 的 `v2.0.0`。

### 5.1 新增表清单

| 域 | 物理表 | 逻辑表 | 主键 | 用途 |
|---|---|---|---|---|
| 生产 | `erp_product_pipelines` | product_pipelines | id | 产品 ↔ 产线**多对多**关联（UNIQUE product_id,pipeline_id） |
| 生产 | `erp_product_bom` | product_bom | bom_id | 产品消耗物料 BOM（单位消耗量） |
| 采购 | `erp_purchase_categories` | purchase_categories | category_id | 采购分类：生产资料 / 办公耗材 / 服务费 |
| 库存 | `erp_inspections` | inspections | inspection_id | 入库质检单（采购单先生成质检单） |
| 库存 | `erp_inbound_orders` | inbound_orders | inbound_id | 入库单，关联质检单 / 来源单据 |
| 物流 | `erp_logistics` | logistics | logistics_id | 物流单，销售单/采购单可关联（采购单可无物流） |
| 财务 | `erp_ledger_entries` | ledger_entries | entry_id | **复式记账**借贷分录（凭证号分组，借贷平衡） |
| 人事 | `erp_roles` | roles | role_id | 角色与权限点（权限管理预留） |
| 客服 | `erp_ticket_types` | ticket_types | type_id | 工单类型：投诉/退款/质量/咨询 |
| AI | `erp_model_configs` | model_configs | config_id | 大模型调用配置（provider/model/base_url/api_key/temperature） |

### 5.2 已有表补充字段

- `erp_products`：+ `status`；`extra` 承载 `specs` / `bom` / `price_tiers`（阶梯报价）/ `description`。
- `erp_stock`：+ `category`（material 生产资料 / semi 半成品 / finished 销售成品 / scrap 报废）。
- `erp_purchase_orders`：+ `category` / `supplier` / `unit_price` / `logistics_id`。
- `erp_sales_orders`：+ `logistics_id`。
- `erp_employees`：+ `role_id`。
- `erp_tickets`：+ `type_id` / `order_id` / `priority`。

### 5.3 自动建库

`application.properties` 的 `spring.datasource.url` 指向 `ai_native_erp`。`StoreConfig` 在建 Hikari 连接池前，先用无库名地址执行 `CREATE DATABASE IF NOT EXISTS ai_native_erp`，因此**全新环境开箱即跑**，无需手工建库。

### 5.4 v2 联动链路验证

- 产品-产线多对多：P001 关联 PL001，反向查询正常；新建产品未关联产线被拒绝。
- 生产完工：按 BOM 扣减 RM01×2、RM02×1，生成成品入库单并入库（P001 账面 500→503）。
- 销售下单：600 件命中阶梯报价 238 分（非目录价 268），生成借贷凭证；从订单可创建退款客服工单。
- 库存质检：采购到货生成质检单 → 质检通过后生成入库单并关联质检 ID。
- 采购生产资料：下单联动库存（待入库 + 待质检），并生成借贷分录。
- 财务：每条业务生成两条分录（借/贷），凭证号相同，借贷平衡。
- 端到端：v2 新能力 18/18 PASS，原 27 项接口回归 27/27 PASS。
