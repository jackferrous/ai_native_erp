# AI Native ERP · React 前端

前后端分离后的独立前端：React 18 + Vite + TypeScript + Ant Design 5 + **Ant Design X**（面向 AI 对话的 React 组件库）。

## 启动

```bash
# 1. 先启动 Java 后端（端口 8766）
cd ../ai-native-erp-java && mvn -o -q spring-boot:run

# 2. 启动前端（端口 5173）
cd ../ai-native-erp-web
npm install
npm run dev
```

浏览器打开 `http://127.0.0.1:5173`。Vite 已把 `/api` 代理到 `http://127.0.0.1:8766`，无需前端配置后端地址。

```bash
npm run typecheck   # 类型检查
npm run build       # 生产构建 -> dist/
```

## 目录

```
src/
├── api/            # REST 客户端 + SSE 流式对话
├── components/     # AgentChat（Ant Design X）、DataTablePage（通用分页表格）
├── pages/          # 总览 / 业务模块 / 硬件 / 流水线 / 飞轮 / 事件流
├── types/api.ts    # 与 OpenAPI 契约一致的类型定义
├── App.tsx         # 布局与菜单（8 大模块 + AI Native + 运维）
└── main.tsx        # 入口（zh_CN 主题）
```

## AI 助理

- 使用 `Bubble.List` + `Sender` + `ThoughtChain`，通过 `POST /api/v1/agent/chat/stream` 的 SSE 事件流实时展示意图、计划、工具调用与确认门控。
- 高风险动作出现「确认执行」按钮，调用 `POST /api/v1/agent/confirm`。
- 每条消息可查看 request_id 并打开决策链 trace 抽屉。
- SSE 失败时后端仍提供同步接口 `/api/v1/agent/chat` 兜底。

## 接口契约

- 人类可读：`../ai-native-erp-java/接口文档_API_v1.md`
- 机器可读：`../ai-native-erp-java/docs/openapi.yaml`（OpenAPI 3.0.3）
- 成功判定统一为 `code === "0"`，`data` 为业务数据，分页响应形如 `{items:[...], meta:{page,page_size,total,total_pages}}`
- 3D 工厂是后端已有的 Three.js 页面，前端通过新窗口打开 `http://127.0.0.1:8766/factory.html`。

## v2 新增能力

- **表格中文化**：所有表格列标题由 `src/i18n/fields.ts` 字典自动翻译，无需逐页改。
- **销售**：快捷建单（价格/规格从生产模块取值，命中阶梯报价）、从订单创建客服工单。
- **生产**：新建产品（规格/BOM/阶梯报价/说明，必须关联产线）、产品↔产线多对多、完工按 BOM 扣料并入库。
- **库存**：分类汇总卡（生产资料/半成品/成品/报废）、质检单生成与判定、入库单关联质检、物流单。
- **采购**：采购分类管理、生产资料采购联动库存与借贷分录。
- **财务**：复式借贷分录看板。
- **人事/客服**：角色权限、工单类型管理。
- **AI 助理**：模型配置（预留接真实 LLM）、对话中直接渲染库存等结构化数据。
- **流水线管理**：可视化新建/编辑（工位编排 + 3D 组件选择 + 布局预览），保留 JSON 高级编辑。
- **数据飞轮**：Recharts 看板（KPI 卡 + 饼图/趋势面积图/柱状图 + 四阶段进度）。

## 端到端验证

后端与前端均启动后，执行（通过 Vite 代理访问真实后端，非 mock）：

```bash
python scripts/e2e_check.py        # 原 27 项回归：27/27 PASS
```

后端 v2 新能力 18 项验证见 `../ai-native-erp-java/scripts/verify_v2.py`（18/18 PASS）。
