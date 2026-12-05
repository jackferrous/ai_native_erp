# AI Native ERP 项目介绍 · 设计方案（DESIGN.md）

> 用途：短视频传播（1–3 分钟）+ 个人简历项目展示
> 规模：20 页（在 17 页基础上，应要求新增第四章「端到端演示路线」含 2 页真实系统实拍）
> 内容侧重：业务价值与痛点 / 技术架构与 AI 能力 / 落地成果与全流程 / 端到端演示路线
> 配套：逐页旁白脚本（实施负责人第一人称叙事版）+ 简历介绍文档
> 更新说明：2026-12-04 新增 P10 Dify 工作流、P11 IM 协同闭环；新增 P17 章节四过渡、P18 控制台实拍、P19 工单与扫码实拍；原结尾页顺延至 P20
> 2026-12-05 更新：P8/P10/P11/P13/P19 插入用户提供的 5 张真实系统截图；旁白脚本整体重写为「无空话、只讲事实与价值」的实施负责人叙事版，围绕工厂智能化、人机协同、AI 提效三条主线

---

## 一、全局视觉约定

### ① 画布与安全区
- 画布 1280×720，padding 上下左右各 60px，内容区 1160×600（y 60–660）
- 页尾 y=670，字号 14px，位置全篇固定
- 四区纵向区间：页眉 60–100 / 标题 110–170 / 正文 185–650 / 页脚 670
- 深色页（封面/章节/高潮/结尾）允许全出血；内容页元素不得越过 60px 安全区

### ② 配色方案（科技未来 · 深色冲击主题，全篇一套不换）
| 槽位 | 深色页取值 | 浅色页取值 |
| --- | --- | --- |
| 主色 accent | `#63A7D4` | `#2E6FB7` |
| 辅色 surface | `#1B2735` | `#FFFFFF` |
| 分隔线 line | `#324250` | `#DCE4EC` |
| 强调色 | `#4DA3FF`（冷蓝紫） | `#2E6FB7` |
| 底色 bg | `#0B1521` | `#F5F7FA` |
| 一级文字 ink | `#FFFFFF` | `#15243A` |
| 二级文字 secondary | `#A9CFE7` | `#3A5A7A` |
| 正文 body | `#E7E8E9` | `#33465C` |
| 辅助 muted | `#C9CCCE` | `#6B7F93` |
| 深色底/深底文字 | `#0B1521` / `#FFFFFF` | — |

- 图表系列色 6：`#24428F` `#3A5CBC` `#63A7D4` `#8FBCE4` `#E3F1F8` `#13263B`
- 色彩面积：深色页 accent ≤15%（Hero 可到 20%）、内容页 accent ≤5%；一页强调色 ≤2–3 处
- 明暗节奏：深底为基调，浅色页作呼吸页，每 4–5 页穿插一次，连续同底色 ≤3 页

### ③ 字体系统
- 中文标题 / 正文：思源黑体（`Noto Sans SC`），标题 Bold、正文 Regular
- 西文 / 大数字：Barlow Condensed，仅用于标题与大数字，开启等宽数字
- 字号阶梯：封面主标 84px / 章节大字 68px / 巨型数据 88px / 页面主标 34px / 卡片小标 24px / 正文 18px / 脚注 14px
- 每页「字体+字号+字重」组合 ≤4 种；相邻层级字号差 ≥4px

### ④ 视觉母题
- 主标题下方 1px 贯通细线（深底用 `#324250`，浅底用 `#DCE4EC`），只落主标题一处
- 眉题（kicker）用主色派生点缀色，14px，每页 ≤1 处
- 页脚左下固定：`AI NATIVE ERP` 徽标文字 + 页码，全篇位置一致

### ⑤ 配图清单（全部来自 P0 真实材料图 + P2 结构化 SVG，零新增生图）
| 文件 | 用途 | 生成方式 | 真实内容 | 使用页 |
| --- | --- | --- | --- | --- |
| `dashboard.png` | 证据/主角 | material | 系统总览：控制台/系统脉搏/AI助理入口 | P5、P18（实拍大图） |
| `schedule_gantt.png` | 主角 | material | 排产计划小时级甘特泳道、多排期分行 | P13 |
| `workorders.png` | 证据 | material | 生产工单列表、状态流转 | P19（实拍） |
| `workorder_detail.png` | 证据 | material | 生产工单详情、中文字段、按状态显示操作 | P19（实拍） |
| `mobile.png` | 证据 | material | 移动端界面 | P9、P19（实拍） |
| `headlamp_front.jpg` | 主角 | material（已压缩 AI 示例图） | 车灯正视图（带卷尺） | P15 |
| `headlamp_internal.jpg` | 证据 | material（已压缩 AI 示例图） | 车灯内部零件 | P15 |
| `agent_chat.png` | 主角 | material（用户提供实拍） | AI 助理查客户列表：执行步骤+重试+10条记录 | P8 |
| `dify_workflow.png` | 主角 | material（用户提供实拍） | Dify 工作流画布：17节点、意图分流、只读查询 | P10 |
| `feishu_chat.jpg` | 主角 | material（用户提供实拍） | 飞书对话：先回执、带 KB-002 依据的回答 | P11 |
| `schedule_drag.png` | 主角 | material（用户提供实拍） | 排产日历：甘特色块拖动、悬停看工单产能 | P13 |
| `material_qr.png` | 主角 | material（用户提供实拍） | 领料单二维码：扫码更新状态、关联出库单 | P19 |
| SVG 架构图 | 主角 | SVG | 五层 AI Native 技术架构 | P7 |
| SVG 状态面板 | 主角 | SVG | 设备/OEE/告警数据面板 | P14 |

---

## 二、逐页设计

### P1 封面
- title: 让业务、AI 与工厂在同一处发生
- type: cover / role: hero / rhythm: peak
- layout: 大字报式（满底深色 + 超大标题 + 副标 + 底部落款）
- visual: 纯深色满底 + 冷蓝紫光晕（SVG 径向渐变，装饰不抢字）
- density: 字数约 60 / 图片 0 张 / 留白约 45%
- anti_pattern: 禁止三等分卡片；禁止标题投影；禁止堆数据
- description: 主标「AI Native ERP」+ 中文宣言「让业务、AI 与工厂在同一处发生」，副标点明"制造业一体化运营控制台"，底部落款"企业 AI 落地实践 · 2026"

### P2 目录
- title: 目录 / CONTENTS
- type: catalog / role: supporting / rhythm: valley
- layout: 经典纵排（浅色底，编号+章节名+页码，1px 行分隔线）
- visual: L1 无，靠排版与留白
- density: 字数约 70 / 图片 0 张 / 留白约 40%
- anti_pattern: 禁止卡片容器；禁止每章写简述
- description: 四章——01 业务价值与痛点（03–05）/ 02 技术架构与 AI 能力（06–11）/ 03 落地成果与全流程（12–16）/ 04 端到端演示路线（17–20），标注页码区间

### P3 章节一过渡
- title: 业务价值与痛点
- type: section / role: transition / rhythm: transition
- layout: 极简章节条（深底，超大编号 01 + 章节名 + 一行概述）
- visual: 暗化大编号「01」作锚点
- density: 字数约 35 / 图片 0 张 / 留白约 60%
- anti_pattern: 禁止四卡片预览；禁止铺满正文段落
- description: 章节序号 01，章节名"业务价值与痛点"，概述"从数据孤岛到一个系统串起全链路"

### P4 痛点页
- title: 制造业数字化的四道断层
- type: content / role: supporting / rhythm: valley
- layout: 对比式 h（左"过去"冷灰区 vs 右"现在"蓝色区，中间竖线）
- visual: SVG 断裂链 vs 闭环示意（结构化）
- density: 字数约 200 / 图片 0 张 / 留白约 22%
- anti_pattern: 禁止等宽卡片横排；禁止只列现象不给结论
- description: 四道断层——系统割裂（销售/生产/库存各说各话）、现场盲区（产线状态靠人工上报）、AI 空转（模型不能执行业务）、响应迟缓（异常隔天才发现）；右侧对应"一体化闭环、实时孪生、可执行 AI、秒级预警"

### P5 价值页
- title: 一个系统，串起从订单到交付的全链路
- type: content / role: supporting / rhythm: valley
- layout: 流程链 g（浅底，横向 5 阶段 + 阶段输出条 + 小证据图）
- visual: L2 dashboard.png（右下角小证据，占约 28%）+ SVG 流程箭头
- density: 字数约 180 / 图片 1 张 / 留白约 20%
- anti_pattern: 禁止把流程做成等宽卡片；禁止图片压字无蒙层
- description: 五阶段——销售订单 → 排产计划 → 生产执行 → 质量入库 → 财务回款，每阶段标注关键动作；底部结论条"业务、AI、工厂共用一套数据与状态机"

### P6 章节二过渡
- title: 技术架构与 AI 能力
- type: section / role: transition / rhythm: transition
- layout: 极简章节条（深底，超大编号 02）
- visual: 暗化大编号「02」
- density: 字数约 35 / 图片 0 张 / 留白约 60%
- anti_pattern: 禁止四卡片预览
- description: 章节序号 02，章节名"技术架构与 AI 能力"，概述"AI Native 架构、角色化助理与开放集成"

### P7 技术架构页
- title: AI Native 五层架构
- type: content / role: supporting / rhythm: valley
- layout: 分层架构图（深底，SVG 五层堆叠，关系决定版式豁免）
- visual: L1 SVG 五层架构图（交互层 / AI 助理层 / 业务能力层 / 数据与事件层 / 设备与集成层）
- density: 字数约 160 / 图片 0 张（SVG） / 留白约 20%
- anti_pattern: 禁止把层级关系做成并列卡片；禁止色块装饰超过焦点色预算
- description: 五层——交互控制台（Web/小程序/飞书）、AI 助理（角色化+工具调用+三协议）、业务能力（销售/生产/WMS/QMS/财务）、数据飞轮与事件总线、设备与集成；右侧标注技术栈 Java8/SpringBoot2.7/React18/MySQL8

### P8 AI 助理页
- title: 从"能问答"到"会执行"的角色化 AI
- type: content / role: supporting / rhythm: valley
- layout: 数据展示 l（浅底，左侧 SVG 对话结构 + 右侧关键指标）
- visual: L2 SVG 对话示意（用户 text 请求 → 意图识别 → 工具调用 → 执行回写）+ 4 个指标
- density: 字数约 190 / 图片 0 张（SVG） / 留白约 20%
- anti_pattern: 禁止把指标等大平铺；禁止图旁无洞察
- description: 关键能力——5 类角色助理（销售/生产/质量/采购/财务）、工具目录权限门控、SSE 流式、三协议（OpenAI/火山方舟/Dify）；指标"150+ 可调用工具接口 / 12h→持久化会话 / 一次请求全链路回写"

### P9 开放集成页
- title: 飞书 · Dify · 小程序 · 二维码，四端接入
- type: content / role: supporting / rhythm: valley
- layout: 卡片组 + 底部结论条 d（浅底，4 张非等宽卡 + mobile.png 证据）
- visual: L2 mobile.png（右上一张卡内）+ FAIcon 渠道图标
- density: 字数约 200 / 图片 1 张 / 留白约 18%
- anti_pattern: 禁止四卡等宽均分；禁止卡片内放装饰线
- description: 四渠道——飞书机器人双向对话与身份隔离、Dify 工作流业务查询、小程序扫码全流程、四类单据二维码；结论条"一个后端，多端触达，身份与权限全程一致"

### P10 Dify 工作流页（新增）
- title: Dify 工作流：意图分流与只读查询
- type: content / role: supporting / rhythm: valley
- layout: 流程链 + 三分支卡片（浅底，顶部"输入→分类器→三分支"横条 + 下方三列卡）
- visual: L1 SVG 意图三分流流程（Box+Text 结构化），无位图
- density: 字数约 230 / 图片 0 张 / 留白约 16%
- anti_pattern: 禁止三卡等均分同一视觉权重（C 分支弱化）；禁止把 17 节点全堆上
- description: 基于用户提供的 ERP业务2.ifpkg 导出包（17 节点、advanced-chat、模型意图版）。顶部用户输入 text → 问题分类器三分流；分支 A 业务查询：LLM 抽取参数 → Code 白名单校验拼串 → 条件判断 → HTTP GET 只读接口 → LLM 汇总；分支 B 知识库：知识检索 → LLM 生成回答；分支 C 写操作：第一批暂不开放白名单门控。结论"业务查询走真实数据、知识库兜底、写操作受控"。

### P11 IM 协同闭环页（新增）
- title: IM 协同闭环：飞书 / 企微 / 钉钉
- type: content / role: supporting / rhythm: valley
- layout: 横向四步流程链 + 左详述右三点（浅底）
- visual: L1 Box+Text 四步链（用户发消息→转发助理→回写结果→回复用户）+ FAIcon
- density: 字数约 220 / 图片 0 张 / 留白约 16%
- anti_pattern: 禁止只讲飞书不提可复用性；禁止把身份隔离与会话隔离混为一谈
- description: 四步链——IM 消息 → 原样转发 AI 助理 → 回写执行结果 → 回复用户。左侧五段闭环：先回执"收到，正在思考"、解析真实 ERP 身份沿用角色与数据范围、按 chatId+senderId 双键隔离会话与待确认计划、群聊 reply 单聊 create、过滤机器人自身消息防循环。右侧三点强调身份隔离/会话隔离/统一后端，结论"飞书已落地，企微/钉钉同一适配层可复用"。

### P12 章节三过渡
- title: 落地成果与全流程
- type: section / role: transition / rhythm: transition
- layout: 极简章节条（深底，超大编号 03）
- visual: 暗化大编号「03」
- density: 字数约 35 / 图片 0 张 / 留白约 60%
- anti_pattern: 禁止四卡片预览
- description: 章节序号 03，章节名"落地成果与全流程"，概述"从排产到孪生到造价分析的可验证成果"

### P13 排产计划页
- title: 小时级排产，多排期自动分行
- type: content / role: supporting / rhythm: valley
- layout: 左图右文 a（浅底，左 60% 截图 + 右 40% 三段文字）
- visual: L1 schedule_gantt.png（左，占 60%）；右侧小标题+要点+结论条
- density: 字数约 150 / 图片 1 张 / 留白约 18%
- anti_pattern: 禁止 50:50 等分；禁止图片被裁掉关键主体
- description: 左图展示小时级甘特泳道（7 天默认视图、同产线多排期上下分行、不同任务分色）；右侧三段——按小时产能排产、拖拽改期精确 to hour、产品与产线兼容校验；结论"排产从'天'精确到'小时'"

### P14 数字孪生页
- title: 产线状态实时可见，异常秒级预警
- type: content / role: supporting / rhythm: valley
- layout: 数据展示 l（深底，左侧 SVG 状态面板占 55% + 右侧洞察）
- visual: L1 SVG 设备状态面板（在线/告警/OEE/产量）+ 关键数字
- density: 字数约 170 / 图片 0 张（SVG） / 留白约 20%
- anti_pattern: 禁止用 SVG 冒充具象工厂照片；禁止图表等大均分
- description: 状态面板展示设备状态色、告警叠加、OEE 与产量读数；右侧洞察——点击下钻工位、历史回放高亮、无事件时基线读数兜底；结论"工厂从'事后上报'变成'实时可见'"

### P15 AI 视觉拆解车灯页（AI 赋能专项，已强化）
- title: AI 视觉拆解车灯：从照片到成本与工艺
- type: content / role: supporting / rhythm: valley
- layout: 左图（AI 视觉输入）+ 右内容（AI 能力链路 + 成本卡 + BOM 表），浅底
- visual: L1 headlamp_front.jpg（左主图）+ headlamp_internal.jpg（左小图）+ AI 五步链路条（Box+Text 结构化）
- density: 字数约 250 / 图片 2 张 / 留白约 14%
- anti_pattern: 禁止只摆造价结果不体现 AI 处理过程；禁止图片自带文字被裁切；禁止图片占满无文字区
- description: 眉题明确「AI 赋能实践」；左侧车灯六视图 + 内部零件照片，顶部「AI 视觉输入」标签；右侧顶部 AI 五步链路：多视图识别 → 尺寸提取 → 部件分割 → 成本估算 → 工艺推理；三个成本指标（AI 估算总成本 ¥384.50 / 建议售价 ¥428.00 / 预估毛利率 10.1%）；BOM 拆解表（透明灯罩 PC+UV 喷涂、灯体壳体 PP+TD20%、反光杯 PBT+真空镀铝、LED 投影模组）每部件标主要工艺；底部结论条「AI 把非结构化照片变成结构化 BOM、工艺路线与成本估算，让报价从经验判断走向数据驱动」

### P16 成果数字页（高潮）
- title: 从可用到可信：50 轮优化打磨全链路
- type: content / role: hero / rhythm: peak
- layout: 巨型数字 + 洞察 a（深底，巨型数字 88px + 一组小指标 + 洞察）
- visual: 巨型数字「50」+ 环形/进度 SVG
- density: 字数约 140 / 图片 0 张（SVG） / 留白约 30%
- anti_pattern: 禁止等宽卡片横排；禁止把核心数字塞进图表卡角落
- description: 巨型数字 50 轮优化；配套指标——86 张能力表、150+ 工具接口、9 大业务模块、69 张单据表全链路可追溯；洞察"每一轮都围绕真实业务漏洞做纠错，形成可验证的闭环"

### P17 章节四过渡页
- title: 端到端演示路线
- type: section / role: transition / rhythm: transition
- layout: 极简章节条（深底，超大编号 04）
- visual: 暗化大编号「04」
- density: 字数约 35 / 图片 0 张 / 留白约 60%
- anti_pattern: 禁止四卡片预览
- description: 章节序号 04，章节名"端到端演示路线"，概述"从真实系统界面看智能化改造的落地成效"

### P18 控制台实拍页
- title: 一体化控制台：九大模块，一个入口
- type: content / role: supporting / rhythm: valley
- layout: 左图右文 a（浅底，左大图 60% 真实截图 + 右 40% 三段标注）
- visual: L1 dashboard.png（系统总览真实截图，占 60%）
- density: 字数约 160 / 图片 1 张 / 留白约 16%
- anti_pattern: 禁止图片被裁掉关键主体；禁止 50:50 等分
- description: 左侧系统总览实拍（左侧一体化导航、系统脉搏、AI助理入口、3D工厂入口）；右侧三段——左侧一体化导航九大模块、总览实时数据、3D 工厂一键直达；结论条"实拍界面：客户现场正在使用的控制台"

### P19 工单与扫码实拍页
- title: 从工单到扫码：生产执行全程留痕
- type: content / role: supporting / rhythm: valley
- layout: 三图并列 + 底部结论条（浅底，工单列表 + 工单详情 + 移动端三张实拍）
- visual: L1 workorders.png + workorder_detail.png + mobile.png（三张真实截图）
- density: 字数约 120 / 图片 3 张 / 留白约 12%
- anti_pattern: 禁止三图等宽均分（移动端窄栏）；禁止图片自带文字被裁切
- description: 三张真实截图——工单列表（状态一目了然）、工单详情（字段中文、操作按状态显示）、小程序（扫码现场执行）；底部结论条"每一步操作都写回同一条业务链，状态可追溯、责任可定位"

### P20 结尾页
- title: 让 AI 真正长在业务里
- type: ending / role: hero / rhythm: peak
- layout: 收束金句 + 落款（深底，大字金句居中偏左 + 落款）
- visual: 冷蓝紫光晕（SVG，装饰）
- density: 字数约 50 / 图片 0 张 / 留白约 55%
- anti_pattern: 禁止只写"谢谢"占整页
- description: 金句"让 AI 真正长在业务里，而不是停在演示里"；落款"AI Native ERP · 企业 AI 落地实践" + 年份
