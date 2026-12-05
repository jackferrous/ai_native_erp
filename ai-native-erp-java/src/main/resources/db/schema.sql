-- =============================================================================
-- AI Native ERP · MySQL 8.0 表结构（兼容 5.7+）
--
-- 设计约定：
-- 1. 物理表名统一 erp_ 前缀，与 Java 逻辑表名一一对应（见 TableSpec）。
-- 2. 每张表拆成「强类型业务列 + extra JSON 扩展列」：
--    - 高频查询/统计字段落强类型列，便于索引与 SQL 聚合；
--    - 还原生 Map 中的嵌套结构（items / specs / payload / metrics / steps 等）
--      保留在 extra JSON，读回时由 MysqlStore 自动展开成顶层字段，
--      因此上层领域代码无需任何改动。
-- 3. 时间列统一 DATETIME(3)，Java 侧负责 ISO 字符串 <-> LocalDateTime 转换。
-- 4. 金额统一 BIGINT（单位：分），避免浮点误差。
-- 5. 不建物理外键：领域联动靠领域事件 + 幂等消费完成，跨上下文不共享 FK。
-- =============================================================================

CREATE TABLE IF NOT EXISTS erp_schema_meta (
  schema_version VARCHAR(32) NOT NULL COMMENT '脚本版本',
  applied_at     DATETIME(3) NOT NULL COMMENT '应用时间',
  created_by  VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '创建人ID',
  updated_by  VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '修改人ID',
  PRIMARY KEY (schema_version)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='数据库脚本版本';

INSERT IGNORE INTO erp_schema_meta (schema_version, applied_at) VALUES ('v1.0.0', NOW(3));
INSERT IGNORE INTO erp_schema_meta (schema_version, applied_at) VALUES ('v2.0.0', NOW(3));
INSERT IGNORE INTO erp_schema_meta (schema_version, applied_at) VALUES ('v3.0.0', NOW(3));

-- ---------------------------- 客户 ------------------------------------------
CREATE TABLE IF NOT EXISTS erp_customers (
  customer_id  VARCHAR(64)  NOT NULL COMMENT '客户ID',
  company      VARCHAR(128) NOT NULL DEFAULT '' COMMENT '公司名称',
  contact      VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '联系人',
  title        VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '联系人职务',
  industry     VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '所属行业',
  region       VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '所在区域',
  level        VARCHAR(16)  NOT NULL DEFAULT '' COMMENT '客户等级 A/B/C',
  wecom_userid VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '企微 userid',
  extra        JSON NULL COMMENT '扩展字段',
  created_at   DATETIME(3) NULL COMMENT '创建时间',
  updated_at   DATETIME(3) NULL COMMENT '更新时间',
  phone       VARCHAR(32)  NOT NULL DEFAULT '' COMMENT '手机号（客户查重用）',
  created_by  VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '创建人ID',
  updated_by  VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '修改人ID',
  PRIMARY KEY (customer_id),
  KEY idx_customers_industry (industry),
  KEY idx_customers_level (level),
  KEY idx_customers_wecom (wecom_userid)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='客户主数据';

-- ---------------------------- 产品 ------------------------------------------
CREATE TABLE IF NOT EXISTS erp_products (
  product_id VARCHAR(64)  NOT NULL COMMENT '产品ID',
  name       VARCHAR(128) NOT NULL DEFAULT '' COMMENT '产品名称',
  list_price BIGINT       NOT NULL DEFAULT 0 COMMENT '目录价（分）',
  category   VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '产品分类',
  status     VARCHAR(32)  NOT NULL DEFAULT 'active' COMMENT '状态 active/inactive',
  extra      JSON NULL COMMENT '规格 specs / BOM 物料 / 阶梯报价 price_tiers / 说明 description',
  created_at DATETIME(3) NULL COMMENT '创建时间',
  updated_at DATETIME(3) NULL COMMENT '更新时间',
  unit        VARCHAR(32)  NOT NULL DEFAULT '' COMMENT '计量单位',
  spec        VARCHAR(256) NOT NULL DEFAULT '' COMMENT '规格（唯一性校验用）',
  created_by  VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '创建人ID',
  updated_by  VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '修改人ID',
  PRIMARY KEY (product_id),
  KEY idx_products_category (category),
  KEY idx_products_status (status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='产品主数据';

-- 产品 ↔ 流水线 多对多关联（一个产品可在多条产线生产，一条产线可生产多个产品）
CREATE TABLE IF NOT EXISTS erp_product_pipelines (
  id          VARCHAR(64) NOT NULL COMMENT '关联ID',
  product_id  VARCHAR(64) NOT NULL COMMENT '产品ID',
  pipeline_id VARCHAR(64) NOT NULL COMMENT '流水线ID',
  is_primary  TINYINT(1)  NOT NULL DEFAULT 0 COMMENT '是否主产线',
  extra       JSON NULL COMMENT '扩展字段',
  created_at  DATETIME(3) NULL COMMENT '创建时间',
  daily_capacity INT NOT NULL DEFAULT 0 COMMENT '该产线生产此产品的日产量',
  created_by  VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '创建人ID',
  updated_by  VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '修改人ID',
  PRIMARY KEY (id),
  UNIQUE KEY uk_product_pipeline (product_id, pipeline_id),
  KEY idx_pp_pipeline (pipeline_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='产品与流水线多对多关联';

-- 产品 BOM：生产单位产品消耗的生产资料
CREATE TABLE IF NOT EXISTS erp_product_bom (
  bom_id     VARCHAR(64) NOT NULL COMMENT 'BOM行ID',
  product_id VARCHAR(64) NOT NULL COMMENT '产品ID',
  material_id VARCHAR(64) NOT NULL COMMENT '消耗物料ID',
  qty_per_unit INT NOT NULL DEFAULT 0 COMMENT '单位产品消耗量',
  extra      JSON NULL COMMENT '扩展字段',
  created_by  VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '创建人ID',
  updated_by  VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '修改人ID',
  PRIMARY KEY (bom_id),
  UNIQUE KEY uk_bom_product_material (product_id, material_id),
  KEY idx_bom_product (product_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='产品物料清单BOM';

-- ---------------------------- 库存 ------------------------------------------
CREATE TABLE IF NOT EXISTS erp_stock (
  stock_id   BIGINT NOT NULL AUTO_INCREMENT COMMENT '自增主键',
  product_id VARCHAR(64) NOT NULL COMMENT '产品ID',
  warehouse  VARCHAR(64) NOT NULL DEFAULT '' COMMENT '仓库',
  category   VARCHAR(32) NOT NULL DEFAULT 'finished' COMMENT '库存分类 material生产资料/semi半成品/finished销售成品/scrap报废',
  on_hand    INT NOT NULL DEFAULT 0 COMMENT '账面库存',
  reserved   INT NOT NULL DEFAULT 0 COMMENT '已预留',
  safety     INT NOT NULL DEFAULT 0 COMMENT '安全库存',
  extra      JSON NULL COMMENT '扩展字段',
  created_at DATETIME(3) NULL COMMENT '创建时间',
  updated_at DATETIME(3) NULL COMMENT '更新时间',
  created_by  VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '创建人ID',
  updated_by  VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '修改人ID',
  PRIMARY KEY (stock_id),
  UNIQUE KEY uk_stock_product_warehouse (product_id, warehouse),
  KEY idx_stock_product (product_id),
  KEY idx_stock_category (category)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='库存台账';

-- ---------------------------- 库存流水 --------------------------------------
CREATE TABLE IF NOT EXISTS erp_stock_movements (
  movement_id VARCHAR(64)  NOT NULL COMMENT '流水ID',
  product_id  VARCHAR(64)  NOT NULL COMMENT '产品ID',
  warehouse   VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '仓库',
  action      VARCHAR(32)  NOT NULL DEFAULT '' COMMENT '动作 inbound/deduct/reserve/release',
  qty         INT          NOT NULL DEFAULT 0 COMMENT '变动数量',
  qty_before  INT          NOT NULL DEFAULT 0 COMMENT '变动前账面库存',
  qty_after   INT          NOT NULL DEFAULT 0 COMMENT '变动后账面库存',
  order_id    VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '关联单据号（优先记出库/入库单ID）',
  biz_type    VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '业务源头类型 outbound/inbound/reservation 等',
  biz_id      VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '业务源头单据ID',
  idempotency_key VARCHAR(191) NOT NULL DEFAULT '' COMMENT '库存变动幂等键',
  reserved_after INT NOT NULL DEFAULT 0 COMMENT '变动后已预留数量',
  occurred_at DATETIME(3) NULL COMMENT '发生时间',
  extra       JSON NULL COMMENT '扩展字段',
  created_by  VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '创建人ID',
  updated_by  VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '修改人ID',
  PRIMARY KEY (movement_id),
  KEY idx_movements_product (product_id),
  KEY idx_movements_order (order_id),
  KEY idx_movements_biz (biz_type, biz_id),
  UNIQUE KEY uk_movements_idem (idempotency_key),
  KEY idx_movements_at (occurred_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='库存出入库流水';

-- ---------------------------- 销售订单 --------------------------------------
CREATE TABLE IF NOT EXISTS erp_sales_orders (
  order_id      VARCHAR(64)  NOT NULL COMMENT '订单ID',
  customer_id   VARCHAR(64)  NOT NULL COMMENT '客户ID',
  company       VARCHAR(128) NOT NULL DEFAULT '' COMMENT '客户公司快照',
  total_amount  BIGINT       NOT NULL DEFAULT 0 COMMENT '订单金额（分）',
  delivery_date VARCHAR(32)  NOT NULL DEFAULT '' COMMENT '交期',
  status        VARCHAR(32)  NOT NULL DEFAULT '' COMMENT '订单状态',
  logistics_id  VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '关联物流单ID',
  extra         JSON NULL COMMENT '订单明细 items 等扩展字段',
  created_at    DATETIME(3) NULL COMMENT '创建时间',
  updated_at    DATETIME(3) NULL COMMENT '更新时间',
  created_by  VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '创建人ID',
  updated_by  VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '修改人ID',
  PRIMARY KEY (order_id),
  KEY idx_orders_customer (customer_id),
  KEY idx_orders_status (status),
  KEY idx_orders_created (created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='销售订单';

-- ---------------------------- 生产工单 --------------------------------------
CREATE TABLE IF NOT EXISTS erp_work_orders (
  workorder_id VARCHAR(64) NOT NULL COMMENT '工单ID',
  order_id     VARCHAR(64) NOT NULL DEFAULT '' COMMENT '来源销售订单',
  product_id   VARCHAR(64) NOT NULL COMMENT '产品ID',
  qty          INT NOT NULL DEFAULT 0 COMMENT '生产数量',
  status       VARCHAR(32) NOT NULL DEFAULT '' COMMENT '工单状态',
  pipeline_id  VARCHAR(64) NOT NULL DEFAULT '' COMMENT '流水线ID',
  extra        JSON NULL COMMENT '扩展字段',
  created_at   DATETIME(3) NULL COMMENT '创建时间',
  completed_at DATETIME(3) NULL COMMENT '完工时间',
  updated_at   DATETIME(3) NULL COMMENT '更新时间',
  planned_start VARCHAR(32) NOT NULL DEFAULT '' COMMENT '计划开始日期',
  planned_end   VARCHAR(32) NOT NULL DEFAULT '' COMMENT '预计入库日期',
  product_name  VARCHAR(128) NOT NULL DEFAULT '' COMMENT '产品名称',
  priority      VARCHAR(32) NOT NULL DEFAULT '正常' COMMENT '优先级 紧急/高/正常/低',
  project_id    VARCHAR(64) NOT NULL DEFAULT '' COMMENT '项目ID',
  project_no    VARCHAR(64) NOT NULL DEFAULT '' COMMENT '项目编号',
  product_code  VARCHAR(128) NOT NULL DEFAULT '' COMMENT '商品编号',
  product_image VARCHAR(512) NOT NULL DEFAULT '' COMMENT '商品图片',
  actual_qty    BIGINT NOT NULL DEFAULT 0 COMMENT '实际生产数',
  due_date      VARCHAR(32) NOT NULL DEFAULT '' COMMENT '交货日期',
  overdue       VARCHAR(16) NOT NULL DEFAULT '0' COMMENT '是否逾期 0/1',
  workshop      VARCHAR(64) NOT NULL DEFAULT '' COMMENT '所属车间/区域',
  operation_progress JSON NULL COMMENT '工序进度明细',
  created_by  VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '创建人ID',
  updated_by  VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '修改人ID',
  PRIMARY KEY (workorder_id),
  KEY idx_wo_order (order_id),
  KEY idx_wo_product (product_id),
  KEY idx_wo_status (status),
  KEY idx_wo_pipeline (pipeline_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='生产工单';

-- ---------------------------- 采购订单 --------------------------------------
CREATE TABLE IF NOT EXISTS erp_purchase_orders (
  purchase_id  VARCHAR(64) NOT NULL COMMENT '采购单ID',
  product_id   VARCHAR(64) NOT NULL COMMENT '物料ID',
  qty          INT NOT NULL DEFAULT 0 COMMENT '采购数量',
  status       VARCHAR(32) NOT NULL DEFAULT '' COMMENT '采购状态',
  category     VARCHAR(64) NOT NULL DEFAULT '' COMMENT '采购分类ID',
  supplier     VARCHAR(128) NOT NULL DEFAULT '' COMMENT '供应商',
  unit_price   BIGINT NOT NULL DEFAULT 0 COMMENT '含税单价（分）',
  logistics_id VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联物流单ID',
  extra        JSON NULL COMMENT '扩展字段',
  created_at   DATETIME(3) NULL COMMENT '创建时间',
  updated_at   DATETIME(3) NULL COMMENT '更新时间',
  created_by  VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '创建人ID',
  updated_by  VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '修改人ID',
  PRIMARY KEY (purchase_id),
  KEY idx_po_product (product_id),
  KEY idx_po_status (status),
  KEY idx_po_category (category)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='采购订单';

-- ---------------------------- 应收 / 应付 -----------------------------------
CREATE TABLE IF NOT EXISTS erp_ars (
  ar_id       VARCHAR(64) NOT NULL COMMENT '应收ID',
  order_id    VARCHAR(64) NOT NULL COMMENT '订单ID',
  amount      BIGINT NOT NULL DEFAULT 0 COMMENT '应收金额（分）',
  status      VARCHAR(32) NOT NULL DEFAULT '' COMMENT '收款状态',
  extra       JSON NULL COMMENT '扩展字段',
  created_at  DATETIME(3) NULL COMMENT '创建时间',
  received_at DATETIME(3) NULL COMMENT '收款时间',
  created_by  VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '创建人ID',
  updated_by  VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '修改人ID',
  PRIMARY KEY (ar_id),
  KEY idx_ar_order (order_id),
  KEY idx_ar_status (status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='应收账款';

CREATE TABLE IF NOT EXISTS erp_aps (
  ap_id       VARCHAR(64) NOT NULL COMMENT '应付ID',
  purchase_id VARCHAR(64) NOT NULL COMMENT '采购单ID',
  amount      BIGINT NOT NULL DEFAULT 0 COMMENT '应付金额（分）',
  status      VARCHAR(32) NOT NULL DEFAULT '' COMMENT '付款状态',
  extra       JSON NULL COMMENT '扩展字段',
  created_at  DATETIME(3) NULL COMMENT '创建时间',
  created_by  VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '创建人ID',
  updated_by  VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '修改人ID',
  PRIMARY KEY (ap_id),
  KEY idx_ap_purchase (purchase_id),
  KEY idx_ap_status (status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='应付账款';

-- ---------------------------- 员工 ------------------------------------------
CREATE TABLE IF NOT EXISTS erp_employees (
  employee_id VARCHAR(64) NOT NULL COMMENT '员工ID',
  name        VARCHAR(64) NOT NULL DEFAULT '' COMMENT '姓名',
  dept        VARCHAR(64) NOT NULL DEFAULT '' COMMENT '部门',
  role        VARCHAR(64) NOT NULL DEFAULT '' COMMENT '岗位',
  role_id     VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联角色ID',
  performance INT NOT NULL DEFAULT 0 COMMENT '绩效积分',
  extra       JSON NULL COMMENT '扩展字段',
  created_at  DATETIME(3) NULL COMMENT '创建时间',
  updated_at  DATETIME(3) NULL COMMENT '更新时间',
  created_by  VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '创建人ID',
  updated_by  VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '修改人ID',
  PRIMARY KEY (employee_id),
  KEY idx_emp_dept (dept),
  KEY idx_emp_role (role_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='员工主数据';

-- ---------------------------- 客服 ------------------------------------------
CREATE TABLE IF NOT EXISTS erp_tickets (
  ticket_id   VARCHAR(64) NOT NULL COMMENT '工单ID',
  customer_id VARCHAR(64) NOT NULL DEFAULT '' COMMENT '客户ID',
  title       VARCHAR(256) NOT NULL DEFAULT '' COMMENT '标题',
  status      VARCHAR(32) NOT NULL DEFAULT '' COMMENT '状态',
  type_id     VARCHAR(64) NOT NULL DEFAULT '' COMMENT '工单类型ID',
  order_id    VARCHAR(64) NOT NULL DEFAULT '' COMMENT '来源销售订单ID',
  priority    VARCHAR(16) NOT NULL DEFAULT 'normal' COMMENT '优先级 low/normal/high',
  extra       JSON NULL COMMENT '扩展字段',
  created_at  DATETIME(3) NULL COMMENT '创建时间',
  updated_at  DATETIME(3) NULL COMMENT '更新时间',
  created_by  VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '创建人ID',
  updated_by  VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '修改人ID',
  PRIMARY KEY (ticket_id),
  KEY idx_ticket_customer (customer_id),
  KEY idx_ticket_status (status),
  KEY idx_ticket_type (type_id),
  KEY idx_ticket_order (order_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='客服工单';

CREATE TABLE IF NOT EXISTS erp_returns (
  return_id  VARCHAR(64) NOT NULL COMMENT '退货单ID',
  order_id   VARCHAR(64) NOT NULL COMMENT '订单ID',
  qty        INT NOT NULL DEFAULT 0 COMMENT '退货数量',
  status     VARCHAR(32) NOT NULL DEFAULT '' COMMENT '状态',
  extra      JSON NULL COMMENT 'Saga 步骤等扩展字段',
  created_at DATETIME(3) NULL COMMENT '创建时间',
  created_by  VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '创建人ID',
  updated_by  VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '修改人ID',
  PRIMARY KEY (return_id),
  KEY idx_return_order (order_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='退货单';

-- ---------------------------- 事件存储（Outbox） ----------------------------
CREATE TABLE IF NOT EXISTS erp_events (
  event_id    VARCHAR(64)  NOT NULL COMMENT '事件ID',
  event_type  VARCHAR(128) NOT NULL COMMENT '事件类型',
  payload     JSON NULL COMMENT '事件载荷',
  status      VARCHAR(32)  NOT NULL DEFAULT 'pending' COMMENT 'pending/delivered/failed',
  occurred_at DATETIME(3) NULL COMMENT '发生时间',
  extra       JSON NULL COMMENT '扩展字段',
  created_at  DATETIME(3) NULL COMMENT '落库时间',
  created_by  VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '创建人ID',
  updated_by  VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '修改人ID',
  PRIMARY KEY (event_id),
  KEY idx_events_type_status (event_type, status),
  KEY idx_events_occurred (occurred_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='领域事件存储 / Transactional Outbox';

-- 幂等消费记录：event_id + consumer 唯一，防止重复消费
CREATE TABLE IF NOT EXISTS erp_processed_events (
  event_key   VARCHAR(255) NOT NULL COMMENT '幂等键 event_id:consumer',
  consumer    VARCHAR(128) NOT NULL DEFAULT '' COMMENT '消费者',
  occurred_at DATETIME(3) NULL COMMENT '消费时间',
  extra       JSON NULL COMMENT '扩展字段',
  created_by  VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '创建人ID',
  updated_by  VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '修改人ID',
  PRIMARY KEY (event_key),
  KEY idx_processed_consumer (consumer)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='事件幂等消费记录';

-- ---------------------------- Saga / 死信 -----------------------------------
CREATE TABLE IF NOT EXISTS erp_sagas (
  saga_id    VARCHAR(64) NOT NULL COMMENT 'SagaID',
  kind       VARCHAR(64) NOT NULL DEFAULT '' COMMENT '类型',
  status     VARCHAR(32) NOT NULL DEFAULT '' COMMENT '状态',
  extra      JSON NULL COMMENT '步骤 steps 等扩展字段',
  created_at DATETIME(3) NULL COMMENT '创建时间',
  updated_at DATETIME(3) NULL COMMENT '更新时间',
  created_by  VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '创建人ID',
  updated_by  VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '修改人ID',
  PRIMARY KEY (saga_id),
  KEY idx_saga_kind (kind),
  KEY idx_saga_status (status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='Saga 事务记录';

CREATE TABLE IF NOT EXISTS erp_dead_letters (
  dead_id    BIGINT NOT NULL AUTO_INCREMENT COMMENT '自增主键',
  event_id   VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '事件ID',
  consumer   VARCHAR(128) NOT NULL DEFAULT '' COMMENT '消费者',
  event_type VARCHAR(128) NOT NULL DEFAULT '' COMMENT '事件类型',
  reason     VARCHAR(512) NOT NULL DEFAULT '' COMMENT '失败原因',
  occurred_at DATETIME(3) NULL COMMENT '发生时间',
  extra      JSON NULL COMMENT '扩展字段',
  created_by  VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '创建人ID',
  updated_by  VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '修改人ID',
  PRIMARY KEY (dead_id),
  KEY idx_dlq_event (event_id),
  KEY idx_dlq_consumer (consumer)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='死信队列';

-- ---------------------------- 定时任务 --------------------------------------
CREATE TABLE IF NOT EXISTS erp_tasks (
  task_id   VARCHAR(64) NOT NULL COMMENT '任务ID',
  title     VARCHAR(256) NOT NULL DEFAULT '' COMMENT '任务标题',
  status    VARCHAR(32) NOT NULL DEFAULT '' COMMENT '状态',
  due_at    DATETIME(3) NULL COMMENT '计划执行时间',
  extra     JSON NULL COMMENT '任务参数扩展字段',
  created_at DATETIME(3) NULL COMMENT '创建时间',
  updated_at DATETIME(3) NULL COMMENT '更新时间',
  created_by  VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '创建人ID',
  updated_by  VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '修改人ID',
  PRIMARY KEY (task_id),
  KEY idx_tasks_status (status),
  KEY idx_tasks_due (due_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='定时任务';

-- ---------------------------- 流水线管理 ------------------------------------
CREATE TABLE IF NOT EXISTS erp_pipelines (
  pipeline_id VARCHAR(64)  NOT NULL COMMENT '流水线ID',
  name        VARCHAR(128) NOT NULL DEFAULT '' COMMENT '流水线名称',
  description VARCHAR(512) NOT NULL DEFAULT '' COMMENT '描述',
  status      VARCHAR(32)  NOT NULL DEFAULT 'draft' COMMENT 'draft/active/stopped',
  work_hours  DECIMAL(4,1) NOT NULL DEFAULT 8.0 COMMENT '每天工作时间（小时），用于排产换算小时产能',
  extra       JSON NULL COMMENT 'stations / components / layout 的 3D 组装布局',
  created_at  DATETIME(3) NULL COMMENT '创建时间',
  updated_at  DATETIME(3) NULL COMMENT '更新时间',
  created_by  VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '创建人ID',
  updated_by  VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '修改人ID',
  PRIMARY KEY (pipeline_id),
  KEY idx_pipeline_status (status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='流水线定义与3D组件布局';

-- ---------------------------- 硬件接入 --------------------------------------
CREATE TABLE IF NOT EXISTS erp_devices (
  device_id VARCHAR(64)  NOT NULL COMMENT '设备ID',
  type      VARCHAR(32)  NOT NULL DEFAULT '' COMMENT 'scanner/sensor',
  name      VARCHAR(128) NOT NULL DEFAULT '' COMMENT '设备名称',
  location  VARCHAR(128) NOT NULL DEFAULT '' COMMENT '安装位置',
  protocol  VARCHAR(32)  NOT NULL DEFAULT 'mock' COMMENT 'mock/serial/tcp/mqtt',
  status    VARCHAR(32)  NOT NULL DEFAULT 'offline' COMMENT 'online/offline',
  station   VARCHAR(32)  NOT NULL DEFAULT '' COMMENT '关联工位',
  extra     JSON NULL COMMENT '设备参数扩展字段',
  created_at DATETIME(3) NULL COMMENT '创建时间',
  updated_at DATETIME(3) NULL COMMENT '更新时间',
  created_by  VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '创建人ID',
  updated_by  VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '修改人ID',
  PRIMARY KEY (device_id),
  KEY idx_devices_type (type),
  KEY idx_devices_status (status),
  KEY idx_devices_station (station)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='硬件设备台账';

CREATE TABLE IF NOT EXISTS erp_device_events (
  event_id    VARCHAR(64) NOT NULL COMMENT '硬件事件ID',
  device_id   VARCHAR(64) NOT NULL COMMENT '设备ID',
  device_type VARCHAR(32) NOT NULL DEFAULT '' COMMENT 'scanner/sensor',
  action      VARCHAR(32) NOT NULL DEFAULT '' COMMENT 'scan/sample/alert',
  code        VARCHAR(256) NOT NULL DEFAULT '' COMMENT '扫码原始内容',
  occurred_at DATETIME(3) NULL COMMENT '发生时间',
  extra       JSON NULL COMMENT 'parsed / reading / inventory 扩展字段',
  created_by  VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '创建人ID',
  updated_by  VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '修改人ID',
  PRIMARY KEY (event_id),
  KEY idx_dev_evt_device (device_id),
  KEY idx_dev_evt_type (device_type),
  KEY idx_dev_evt_at (occurred_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='硬件事件流水';

-- ---------------------------- 数据飞轮 --------------------------------------
CREATE TABLE IF NOT EXISTS erp_flywheel (
  id          VARCHAR(64) NOT NULL COMMENT '记录ID',
  kind        VARCHAR(32) NOT NULL COMMENT 'sales/production/logistics',
  ref_id      VARCHAR(64) NOT NULL DEFAULT '' COMMENT '来源单据ID',
  occurred_at DATETIME(3) NULL COMMENT '记录时间（Java 字段 recorded_at）',
  extra       JSON NULL COMMENT 'metrics 指标扩展字段',
  created_by  VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '创建人ID',
  updated_by  VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '修改人ID',
  PRIMARY KEY (id),
  KEY idx_flywheel_kind (kind),
  KEY idx_flywheel_ref (ref_id),
  KEY idx_flywheel_at (occurred_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='数据飞轮指标沉淀';

-- ---------------------------- Agent 决策链 ----------------------------------
CREATE TABLE IF NOT EXISTS erp_agent_traces (
  request_id VARCHAR(64)  NOT NULL COMMENT '请求ID（trace 主键）',
  plan_id    VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '计划ID',
  intent     VARCHAR(128) NOT NULL DEFAULT '' COMMENT '识别出的意图',
  status     VARCHAR(32)  NOT NULL DEFAULT '' COMMENT 'created/waiting/done',
  slots      JSON NULL COMMENT '意图槽位',
  steps      JSON NULL COMMENT '执行轨迹 steps',
  extra      JSON NULL COMMENT '扩展字段',
  created_at DATETIME(3) NULL COMMENT '创建时间',
  updated_at DATETIME(3) NULL COMMENT '更新时间',
  created_by  VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '创建人ID',
  updated_by  VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '修改人ID',
  PRIMARY KEY (request_id),
  KEY idx_trace_plan (plan_id),
  KEY idx_trace_intent (intent),
  KEY idx_trace_status (status),
  KEY idx_trace_created (created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='AI Agent 决策链 trace';

-- ============================================================================
-- v2.0.0 新增业务表（多模块联动扩展）
-- =============================================================================

-- ---------------------------- 采购分类 --------------------------------------
CREATE TABLE IF NOT EXISTS erp_purchase_categories (
  category_id VARCHAR(64) NOT NULL COMMENT '分类ID',
  name        VARCHAR(64) NOT NULL COMMENT '分类名称',
  code        VARCHAR(32) NOT NULL DEFAULT '' COMMENT 'type/material/office/service 等编码',
  description VARCHAR(256) NOT NULL DEFAULT '' COMMENT '说明',
  extra       JSON NULL COMMENT '扩展字段',
  created_at  DATETIME(3) NULL COMMENT '创建时间',
  created_by  VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '创建人ID',
  updated_by  VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '修改人ID',
  PRIMARY KEY (category_id),
  KEY idx_purcat_code (code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='采购分类';

-- ---------------------------- 质检单 ----------------------------------------
CREATE TABLE IF NOT EXISTS erp_inspections (
  inspection_id VARCHAR(64) NOT NULL COMMENT '质检单ID',
  purchase_id   VARCHAR(64) NOT NULL DEFAULT '' COMMENT '来源采购单ID',
  product_id    VARCHAR(64) NOT NULL COMMENT '物料/产品ID',
  qty           INT NOT NULL DEFAULT 0 COMMENT '送检数量',
  passed_qty    INT NOT NULL DEFAULT 0 COMMENT '合格数量',
  result        VARCHAR(32) NOT NULL DEFAULT 'pending' COMMENT 'pending/pass/fail',
  inspector     VARCHAR(64) NOT NULL DEFAULT '' COMMENT '检验员',
  remark        VARCHAR(512) NOT NULL DEFAULT '' COMMENT '检验说明',
  extra         JSON NULL COMMENT '扩展字段',
  created_at    DATETIME(3) NULL COMMENT '创建时间',
  created_by  VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '创建人ID',
  updated_by  VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '修改人ID',
  PRIMARY KEY (inspection_id),
  KEY idx_insp_purchase (purchase_id),
  KEY idx_insp_result (result)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='入库质检单';

-- ---------------------------- 入库单 ----------------------------------------
CREATE TABLE IF NOT EXISTS erp_inbound_orders (
  inbound_id    VARCHAR(64) NOT NULL COMMENT '入库单ID',
  inspection_id VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联质检单ID',
  ref_type      VARCHAR(32) NOT NULL DEFAULT '' COMMENT '来源类型 purchase/production/return',
  ref_id        VARCHAR(64) NOT NULL DEFAULT '' COMMENT '来源单据ID',
  product_id    VARCHAR(64) NOT NULL COMMENT '产品/物料ID',
  qty           INT NOT NULL DEFAULT 0 COMMENT '入库数量',
  warehouse     VARCHAR(64) NOT NULL DEFAULT '' COMMENT '入库仓库',
  category      VARCHAR(32) NOT NULL DEFAULT 'finished' COMMENT '入库库存分类',
  status        VARCHAR(32) NOT NULL DEFAULT 'pending' COMMENT 'pending/done',
  extra         JSON NULL COMMENT '扩展字段',
  created_at    DATETIME(3) NULL COMMENT '创建时间',
  updated_at    DATETIME(3) NULL COMMENT '更新时间',
  created_by  VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '创建人ID',
  updated_by  VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '修改人ID',
  PRIMARY KEY (inbound_id),
  KEY idx_inbound_insp (inspection_id),
  KEY idx_inbound_ref (ref_type, ref_id),
  KEY idx_inbound_status (status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='入库单';

-- ---------------------------- 物流单 ----------------------------------------
CREATE TABLE IF NOT EXISTS erp_logistics (
  logistics_id VARCHAR(64) NOT NULL COMMENT '物流单ID',
  ref_type     VARCHAR(32) NOT NULL DEFAULT '' COMMENT '关联类型 sales/purchase',
  ref_id       VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联单据ID（采购单可为空）',
  carrier      VARCHAR(64) NOT NULL DEFAULT '' COMMENT '承运商',
  tracking_no  VARCHAR(64) NOT NULL DEFAULT '' COMMENT '运单号',
  origin       VARCHAR(128) NOT NULL DEFAULT '' COMMENT '发货地',
  destination  VARCHAR(128) NOT NULL DEFAULT '' COMMENT '收货地',
  status       VARCHAR(32) NOT NULL DEFAULT 'pending' COMMENT 'pending/shipped/delivered',
  extra        JSON NULL COMMENT '扩展字段',
  created_at   DATETIME(3) NULL COMMENT '创建时间',
  updated_at   DATETIME(3) NULL COMMENT '更新时间',
  created_by  VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '创建人ID',
  updated_by  VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '修改人ID',
  PRIMARY KEY (logistics_id),
  KEY idx_logi_ref (ref_type, ref_id),
  KEY idx_logi_tracking (tracking_no),
  KEY idx_logi_status (status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='物流单';

-- ---------------------------- 财务借贷单据 ----------------------------------
CREATE TABLE IF NOT EXISTS erp_ledger_entries (
  entry_id    VARCHAR(64) NOT NULL COMMENT '分录ID',
  voucher_no  VARCHAR(64) NOT NULL COMMENT '凭证号',
  ref_type    VARCHAR(32) NOT NULL DEFAULT '' COMMENT '来源类型 sales/purchase',
  ref_id      VARCHAR(64) NOT NULL DEFAULT '' COMMENT '来源单据ID',
  summary     VARCHAR(256) NOT NULL DEFAULT '' COMMENT '摘要',
  account     VARCHAR(64) NOT NULL DEFAULT '' COMMENT '会计科目',
  debit       BIGINT NOT NULL DEFAULT 0 COMMENT '借方金额（分）',
  credit      BIGINT NOT NULL DEFAULT 0 COMMENT '贷方金额（分）',
  extra       JSON NULL COMMENT '扩展字段',
  created_at  DATETIME(3) NULL COMMENT '创建时间',
  created_by  VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '创建人ID',
  updated_by  VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '修改人ID',
  PRIMARY KEY (entry_id),
  KEY idx_ledger_voucher (voucher_no),
  KEY idx_ledger_ref (ref_type, ref_id),
  KEY idx_ledger_account (account)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='财务借贷分录（复式记账）';

-- ---------------------------- 角色与权限（预留） ----------------------------
CREATE TABLE IF NOT EXISTS erp_roles (
  role_id     VARCHAR(64) NOT NULL COMMENT '角色ID',
  name        VARCHAR(64) NOT NULL COMMENT '角色名称',
  code        VARCHAR(32) NOT NULL DEFAULT '' COMMENT '角色编码 sales/procurement/production/finance/hr/service/admin',
  permissions JSON NULL COMMENT '权限点数组',
  description VARCHAR(256) NOT NULL DEFAULT '' COMMENT '说明',
  extra       JSON NULL COMMENT '扩展字段',
  created_at  DATETIME(3) NULL COMMENT '创建时间',
  created_by  VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '创建人ID',
  updated_by  VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '修改人ID',
  PRIMARY KEY (role_id),
  KEY idx_role_code (code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='角色定义（权限管理预留）';

-- ---------------------------- 客服工单类型 ----------------------------------
CREATE TABLE IF NOT EXISTS erp_ticket_types (
  type_id     VARCHAR(64) NOT NULL COMMENT '类型ID',
  name        VARCHAR(64) NOT NULL COMMENT '类型名称',
  code        VARCHAR(32) NOT NULL DEFAULT '' COMMENT 'complaint/refund/quality/consult/other',
  description VARCHAR(256) NOT NULL DEFAULT '' COMMENT '说明',
  extra       JSON NULL COMMENT '扩展字段',
  created_at  DATETIME(3) NULL COMMENT '创建时间',
  created_by  VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '创建人ID',
  updated_by  VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '修改人ID',
  PRIMARY KEY (type_id),
  KEY idx_tickettype_code (code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='客服工单类型';

-- ---------------------------- AI 模型配置（每位用户一条，新配置使旧配置失效）----------------------------
CREATE TABLE IF NOT EXISTS erp_model_configs (
  config_id   VARCHAR(64) NOT NULL COMMENT '配置ID',
  user_id     VARCHAR(64) NOT NULL DEFAULT '' COMMENT '归属用户ID（一人一条，新配置自动失效旧配置）',
  name        VARCHAR(64) NOT NULL DEFAULT 'default' COMMENT '配置名称',
  provider    VARCHAR(64) NOT NULL DEFAULT 'mock' COMMENT '供应商 mock/openai/deepseek/qwen/custom',
  model       VARCHAR(64) NOT NULL DEFAULT '' COMMENT '模型名',
  base_url    VARCHAR(256) NOT NULL DEFAULT '' COMMENT 'API Base URL',
  api_key     VARCHAR(256) NOT NULL DEFAULT '' COMMENT 'API Key（脱敏展示）',
  active      TINYINT(1) NOT NULL DEFAULT 1 COMMENT '是否当前生效（1 生效，历史配置为 0）',
  extra       JSON NULL COMMENT '扩展字段',
  created_at  DATETIME(3) NULL COMMENT '创建时间',
  updated_at  DATETIME(3) NULL COMMENT '更新时间',
  created_by  VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '创建人ID',
  updated_by  VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '修改人ID',
  PRIMARY KEY (config_id),
  KEY idx_modelcfg_user (user_id, active)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='AI 模型调用配置（按用户隔离）';

-- ---------------------------- AI 助理聊天记录 ------------------------------------
CREATE TABLE IF NOT EXISTS erp_chat_sessions (
  session_id  VARCHAR(64) NOT NULL COMMENT '会话ID',
  user_id     VARCHAR(64) NOT NULL DEFAULT '' COMMENT '归属用户ID',
  title       VARCHAR(256) NOT NULL DEFAULT '新会话' COMMENT '会话标题（取首条用户消息）',
  last_message VARCHAR(512) NOT NULL DEFAULT '' COMMENT '最后一条消息摘要',
  extra       JSON NULL COMMENT '扩展字段',
  created_at  DATETIME(3) NULL COMMENT '创建时间',
  updated_at  DATETIME(3) NULL COMMENT '更新时间',
  created_by  VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '创建人ID',
  updated_by  VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '修改人ID',
  PRIMARY KEY (session_id),
  KEY idx_chatsession_user (user_id, updated_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='AI 助理会话';

CREATE TABLE IF NOT EXISTS erp_chat_messages (
  message_id  VARCHAR(64) NOT NULL COMMENT '消息ID',
  session_id  VARCHAR(64) NOT NULL DEFAULT '' COMMENT '会话ID',
  user_id     VARCHAR(64) NOT NULL DEFAULT '' COMMENT '归属用户ID',
  role        VARCHAR(16) NOT NULL DEFAULT 'user' COMMENT '角色 user/assistant/system',
  content     TEXT NULL COMMENT '消息内容',
  request_id  VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联的 Agent request_id',
  intent      VARCHAR(64) NOT NULL DEFAULT '' COMMENT '识别到的意图',
  meta        JSON NULL COMMENT '扩展字段（plan/results 摘要等）',
  extra       JSON NULL COMMENT '扩展字段（存储层通用列）',
  created_at  DATETIME(3) NULL COMMENT '创建时间',
  created_by  VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '创建人ID',
  updated_by  VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '修改人ID',
  PRIMARY KEY (message_id),
  KEY idx_chatmsg_session (session_id, created_at),
  KEY idx_chatmsg_user (user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='AI 助理聊天消息';

-- ---------------------------- 排产物料领用单 --------------------------------
CREATE TABLE IF NOT EXISTS erp_material_issues (
  issue_id     VARCHAR(64) NOT NULL COMMENT '领用单ID',
  workorder_id VARCHAR(64) NOT NULL COMMENT '生产工单ID',
  product_id   VARCHAR(64) NOT NULL COMMENT '产出产品ID',
  material_id  VARCHAR(64) NOT NULL COMMENT '领用物料ID',
  qty          INT NOT NULL DEFAULT 0 COMMENT '实际领用数量（可在排产弹窗修改）',
  available    INT NOT NULL DEFAULT 0 COMMENT '排产时可用库存（仅供参考）',
  warehouse    VARCHAR(64) NOT NULL DEFAULT '' COMMENT '领用仓库（与出库单/库存台账一致）',
  status       VARCHAR(32) NOT NULL DEFAULT 'issued' COMMENT 'issued/shortage',
  operator     VARCHAR(64) NOT NULL DEFAULT '' COMMENT '操作人',
  outbound_id  VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联出库单ID',
  outbound_no  VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联出库单号（冗余展示）',
  extra        JSON NULL COMMENT '扩展字段（不足原因等）',
  created_at   DATETIME(3) NULL COMMENT '创建时间',
  updated_at   DATETIME(3) NULL COMMENT '更新时间',
  created_by  VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '创建人ID',
  updated_by  VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '修改人ID',
  PRIMARY KEY (issue_id),
  KEY idx_issue_wo (workorder_id),
  KEY idx_issue_material (material_id),
  KEY idx_issue_outbound (outbound_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='生产排产物料领用单';



-- ---------------------------- 用户（v3 认证 / 审计）----------------------------
CREATE TABLE IF NOT EXISTS erp_users (
  user_id       VARCHAR(64)  NOT NULL COMMENT '用户ID',
  username      VARCHAR(64)  NOT NULL COMMENT '登录用户名',
  password_hash VARCHAR(128) NOT NULL DEFAULT '' COMMENT '密码摘要',
  real_name     VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '姓名',
  role_id       VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '角色ID',
  role_code     VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '角色编码',
  data_scope    VARCHAR(32)  NOT NULL DEFAULT 'self' COMMENT '数据范围 self/dept/all',
  manager_id    VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '直属上级用户ID（组织树）',
  dept          VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '部门',
  status        VARCHAR(32)  NOT NULL DEFAULT 'active' COMMENT 'active/disabled',
  extra         JSON NULL COMMENT '扩展字段',
  created_by    VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '创建人ID',
  updated_by    VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '修改人ID',
  created_at    DATETIME(3) NULL COMMENT '创建时间',
  updated_at    DATETIME(3) NULL COMMENT '更新时间',
  PRIMARY KEY (user_id),
  UNIQUE KEY uk_users_username (username),
  KEY idx_users_manager (manager_id),
  KEY idx_users_role (role_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='系统用户';

-- ---------------------------- 操作日志 ----------------------------------------
CREATE TABLE IF NOT EXISTS erp_operation_logs (
  log_id          VARCHAR(64)  NOT NULL COMMENT '日志ID',
  module          VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '模块',
  action          VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '动作',
  permission_code VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '权限码',
  target_id       VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '目标记录ID',
  detail          VARCHAR(512) NOT NULL DEFAULT '' COMMENT '详情',
  client_ip       VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '客户端IP',
  extra           JSON NULL COMMENT '扩展字段',
  created_by      VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '创建人ID',
  updated_by      VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '修改人ID',
  occurred_at     DATETIME(3) NULL COMMENT '发生时间',
  PRIMARY KEY (log_id),
  KEY idx_oplog_user (created_by),
  KEY idx_oplog_at (occurred_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='操作审计日志';

-- ---------------------------- 发票 --------------------------------------------
CREATE TABLE IF NOT EXISTS erp_invoices (
  invoice_id VARCHAR(64)  NOT NULL COMMENT '发票ID',
  ref_type   VARCHAR(32)  NOT NULL DEFAULT '' COMMENT 'sales/purchase',
  ref_id     VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '关联单据ID',
  invoice_no VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '发票号码',
  title      VARCHAR(128) NOT NULL DEFAULT '' COMMENT '发票抬头',
  amount     BIGINT       NOT NULL DEFAULT 0 COMMENT '价税合计（分）',
  status     VARCHAR(32)  NOT NULL DEFAULT 'draft' COMMENT 'draft/issued/void',
  issued_at  VARCHAR(32)  NOT NULL DEFAULT '' COMMENT '开票日期',
  extra      JSON NULL COMMENT '扩展字段',
  created_by VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '创建人ID',
  updated_by VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '修改人ID',
  created_at DATETIME(3) NULL COMMENT '创建时间',
  updated_at DATETIME(3) NULL COMMENT '更新时间',
  PRIMARY KEY (invoice_id),
  KEY idx_inv_ref (ref_type, ref_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='发票登记';

-- ==========================================================================
-- v4.1.0 标准化库存(WMS 业界模型)：仓库 / 库位 / 批次 / 明细账 / 事务流水 / 预留 / 盘点
-- 设计要点：
--   1. 库存明细账按 产品×仓库×库位×批次 粒度，唯一键保证幂等 upsert；
--   2. version 乐观锁防止并发超卖；available 口径统一 = on_hand - reserved - frozen；
--   3. 事务流水 append-only，idempotency_key 唯一键实现跨请求幂等；
--   4. 预留单支持过期释放与部分核销，FIFO/FEFO 由批次效期驱动。
-- ==========================================================================

CREATE TABLE IF NOT EXISTS erp_warehouses (
  warehouse_id VARCHAR(64)  NOT NULL COMMENT '仓库ID',
  code         VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '仓库编码',
  name         VARCHAR(128) NOT NULL DEFAULT '' COMMENT '仓库名称',
  type         VARCHAR(32)  NOT NULL DEFAULT 'normal' COMMENT 'normal成品仓/material原料仓/boundied保税仓/virtual虚拟仓',
  status       VARCHAR(32)  NOT NULL DEFAULT 'active' COMMENT 'active/disabled',
  address      VARCHAR(256) NOT NULL DEFAULT '' COMMENT '地址',
  manager      VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '负责人',
  extra        JSON NULL COMMENT '扩展字段',
  created_at   DATETIME(3) NULL,
  updated_at   DATETIME(3) NULL,
  created_by   VARCHAR(64)  NOT NULL DEFAULT '',
  updated_by   VARCHAR(64)  NOT NULL DEFAULT '',
  PRIMARY KEY (warehouse_id),
  UNIQUE KEY uk_wh_code (code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='仓库主数据';

CREATE TABLE IF NOT EXISTS erp_locations (
  location_id  VARCHAR(64)  NOT NULL COMMENT '库位ID',
  warehouse_id VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '仓库ID',
  warehouse    VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '仓库编码/名称(冗余)',
  code         VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '库位编码 如 A-01-02-03',
  zone         VARCHAR(32)  NOT NULL DEFAULT '' COMMENT '库区',
  aisle        VARCHAR(32)  NOT NULL DEFAULT '' COMMENT '巷道',
  rack         VARCHAR(32)  NOT NULL DEFAULT '' COMMENT '货架',
  level        VARCHAR(32)  NOT NULL DEFAULT '' COMMENT '层',
  bin          VARCHAR(32)  NOT NULL DEFAULT '' COMMENT '位',
  status       VARCHAR(32)  NOT NULL DEFAULT 'active' COMMENT 'active/disabled/frozen',
  capacity     BIGINT       NOT NULL DEFAULT 0 COMMENT '容量(件)',
  extra        JSON NULL COMMENT '扩展字段',
  created_at   DATETIME(3) NULL,
  updated_at   DATETIME(3) NULL,
  created_by   VARCHAR(64)  NOT NULL DEFAULT '',
  updated_by   VARCHAR(64)  NOT NULL DEFAULT '',
  PRIMARY KEY (location_id),
  UNIQUE KEY uk_loc_code (warehouse, code),
  KEY idx_loc_wh (warehouse_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='库位主数据';

CREATE TABLE IF NOT EXISTS erp_inventory_batches (
  batch_id        VARCHAR(64)  NOT NULL COMMENT '批次ID',
  batch_no        VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '批次号',
  product_id      VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '产品/物料ID',
  warehouse       VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '仓库',
  production_date VARCHAR(32)  NOT NULL DEFAULT '' COMMENT '生产日期',
  expiry_date     VARCHAR(32)  NOT NULL DEFAULT '' COMMENT '失效日期(FEFO 依据)',
  supplier        VARCHAR(128) NOT NULL DEFAULT '' COMMENT '供应商',
  quality_status  VARCHAR(32)  NOT NULL DEFAULT 'qualified' COMMENT 'qualified合格/hold待检/rejected不合格',
  qty             BIGINT       NOT NULL DEFAULT 0 COMMENT '批次数量',
  extra           JSON NULL COMMENT '扩展字段',
  created_at      DATETIME(3) NULL,
  updated_at      DATETIME(3) NULL,
  created_by      VARCHAR(64)  NOT NULL DEFAULT '',
  updated_by      VARCHAR(64)  NOT NULL DEFAULT '',
  PRIMARY KEY (batch_id),
  UNIQUE KEY uk_batch (product_id, warehouse, batch_no),
  KEY idx_batch_expiry (expiry_date),
  KEY idx_batch_product (product_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='库存批次台账';

CREATE TABLE IF NOT EXISTS erp_inventory_items (
  item_id        VARCHAR(64)  NOT NULL COMMENT '明细账ID',
  product_id     VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '产品/物料ID',
  material_id    VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '物料编码(冗余展示)',
  product_name   VARCHAR(128) NOT NULL DEFAULT '' COMMENT '产品名称(冗余展示)',
  unit           VARCHAR(32)  NOT NULL DEFAULT '件' COMMENT '计量单位',
  category       VARCHAR(32)  NOT NULL DEFAULT 'finished' COMMENT 'material/semi/finished/scrap',
  warehouse      VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '仓库',
  location_id    VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '库位ID',
  location_code  VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '库位编码',
  batch_no       VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '批次号',
  expiry_date    VARCHAR(32)  NOT NULL DEFAULT '' COMMENT '失效日期',
  on_hand        BIGINT       NOT NULL DEFAULT 0 COMMENT '账面库存(在库实物)',
  reserved       BIGINT       NOT NULL DEFAULT 0 COMMENT '已预留',
  in_transit     BIGINT       NOT NULL DEFAULT 0 COMMENT '在途(采购在途/调拨在途)',
  frozen         BIGINT       NOT NULL DEFAULT 0 COMMENT '冻结(质检锁定/不良隔离)',
  safety         BIGINT       NOT NULL DEFAULT 0 COMMENT '安全库存',
  available      BIGINT       NOT NULL DEFAULT 0 COMMENT '可用库存 = on_hand - reserved - frozen',
  version        BIGINT       NOT NULL DEFAULT 0 COMMENT '乐观锁版本号',
  quality_status VARCHAR(32)  NOT NULL DEFAULT 'qualified' COMMENT 'qualified/hold/rejected',
  extra          JSON NULL COMMENT '扩展字段',
  created_at     DATETIME(3) NULL,
  updated_at     DATETIME(3) NULL,
  created_by     VARCHAR(64)  NOT NULL DEFAULT '',
  updated_by     VARCHAR(64)  NOT NULL DEFAULT '',
  PRIMARY KEY (item_id),
  UNIQUE KEY uk_item (product_id, warehouse, location_code, batch_no),
  KEY idx_item_product (product_id),
  KEY idx_item_wh (warehouse),
  KEY idx_item_loc (location_code),
  KEY idx_item_batch (batch_no)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='库存明细账(产品×仓库×库位×批次)';

CREATE TABLE IF NOT EXISTS erp_inventory_transactions (
  transaction_id    VARCHAR(64)  NOT NULL COMMENT '事务流水ID',
  idempotency_key   VARCHAR(128) NOT NULL DEFAULT '' COMMENT '幂等键(业务唯一,防止重复提交)',
  biz_type          VARCHAR(32)  NOT NULL DEFAULT '' COMMENT '业务类型 purchase_in/sales_out/production_issue/production_in/transfer/adjust/return/reserve',
  biz_id            VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '业务单据号',
  action            VARCHAR(32)  NOT NULL DEFAULT '' COMMENT '动作 inbound/deduct/reserve/release/transfer/adjust/freeze/unfreeze',
  product_id        VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '产品/物料ID',
  warehouse         VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '仓库',
  location_code     VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '库位编码',
  batch_no          VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '批次号',
  qty               BIGINT       NOT NULL DEFAULT 0 COMMENT '变动数量(正数)',
  direction         VARCHAR(16)  NOT NULL DEFAULT '' COMMENT 'in/out',
  qty_before        BIGINT       NOT NULL DEFAULT 0 COMMENT '变动前账面库存',
  qty_after         BIGINT       NOT NULL DEFAULT 0 COMMENT '变动后账面库存',
  available_before  BIGINT       NOT NULL DEFAULT 0 COMMENT '变动前可用库存',
  available_after   BIGINT       NOT NULL DEFAULT 0 COMMENT '变动后可用库存',
  operator          VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '操作人(业务语义,区别于审计字段)',
  reason            VARCHAR(256) NOT NULL DEFAULT '' COMMENT '原因/备注',
  reversal_of       VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '冲销的原事务ID(负数冲正)',
  extra             JSON NULL COMMENT '扩展字段',
  occurred_at       DATETIME(3) NULL COMMENT '发生时间',
  created_by        VARCHAR(64)  NOT NULL DEFAULT '',
  updated_by        VARCHAR(64)  NOT NULL DEFAULT '',
  PRIMARY KEY (transaction_id),
  UNIQUE KEY uk_txn_idem (idempotency_key),
  KEY idx_txn_product (product_id),
  KEY idx_txn_biz (biz_type, biz_id),
  KEY idx_txn_at (occurred_at),
  KEY idx_txn_reversal (reversal_of)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='库存事务流水(不可变账本)';

CREATE TABLE IF NOT EXISTS erp_inventory_reservations (
  reservation_id VARCHAR(64)  NOT NULL COMMENT '预留单ID',
  product_id     VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '产品/物料ID',
  warehouse      VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '仓库',
  location_code  VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '库位编码',
  batch_no       VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '批次号',
  qty            BIGINT       NOT NULL DEFAULT 0 COMMENT '预留数量',
  biz_type       VARCHAR(32)  NOT NULL DEFAULT '' COMMENT '预留业务类型 sales_order/production',
  biz_id         VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '业务单据号',
  status         VARCHAR(32)  NOT NULL DEFAULT 'active' COMMENT 'active/released/consumed/expired',
  extra          JSON NULL COMMENT '扩展字段',
  created_at     DATETIME(3) NULL,
  updated_at     DATETIME(3) NULL,
  expires_at     DATETIME(3) NULL COMMENT '过期时间(超时自动释放)',
  released_at    DATETIME(3) NULL COMMENT '释放时间',
  created_by     VARCHAR(64)  NOT NULL DEFAULT '',
  updated_by     VARCHAR(64)  NOT NULL DEFAULT '',
  PRIMARY KEY (reservation_id),
  KEY idx_res_biz (biz_type, biz_id),
  KEY idx_res_status (status),
  KEY idx_res_expire (expires_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='库存预留单';

CREATE TABLE IF NOT EXISTS erp_inventory_counts (
  count_id     VARCHAR(64)  NOT NULL COMMENT '盘点单ID',
  warehouse    VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '仓库',
  location_code VARCHAR(64) NOT NULL DEFAULT '' COMMENT '库位编码(可空=全仓)',
  status       VARCHAR(32)  NOT NULL DEFAULT 'draft' COMMENT 'draft/counting/done/cancelled',
  count_date   VARCHAR(32)  NOT NULL DEFAULT '' COMMENT '盘点日期',
  operator     VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '盘点人',
  remark       VARCHAR(256) NOT NULL DEFAULT '' COMMENT '备注',
  extra        JSON NULL COMMENT '扩展字段',
  created_at   DATETIME(3) NULL,
  updated_at   DATETIME(3) NULL,
  created_by   VARCHAR(64)  NOT NULL DEFAULT '',
  updated_by   VARCHAR(64)  NOT NULL DEFAULT '',
  PRIMARY KEY (count_id),
  KEY idx_count_status (status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='库存盘点单';

CREATE TABLE IF NOT EXISTS erp_inventory_count_lines (
  line_id       VARCHAR(64)  NOT NULL COMMENT '盘点明细ID',
  count_id      VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '盘点单ID',
  product_id    VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '产品/物料ID',
  location_code VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '库位编码',
  batch_no      VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '批次号',
  book_qty      BIGINT       NOT NULL DEFAULT 0 COMMENT '账面数量',
  actual_qty    BIGINT       NOT NULL DEFAULT 0 COMMENT '实盘数量',
  difference    BIGINT       NOT NULL DEFAULT 0 COMMENT '差异 = actual - book',
  status        VARCHAR(32)  NOT NULL DEFAULT 'pending' COMMENT 'pending/adjusted',
  extra         JSON NULL COMMENT '扩展字段',
  created_at    DATETIME(3) NULL,
  created_by    VARCHAR(64)  NOT NULL DEFAULT '',
  updated_by    VARCHAR(64)  NOT NULL DEFAULT '',
  PRIMARY KEY (line_id),
  KEY idx_cl_count (count_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='库存盘点明细';

-- ==========================================================================
-- v4.1.0 硬件接入高可用扩展：设备类型注册表 / 命令下发 / 心跳
-- ==========================================================================

CREATE TABLE IF NOT EXISTS erp_device_types (
  type_id     VARCHAR(64)  NOT NULL COMMENT '类型ID',
  code        VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '类型编码 scanner/sensor/agv/plc/rfid',
  name        VARCHAR(128) NOT NULL DEFAULT '' COMMENT '类型名称',
  category    VARCHAR(32)  NOT NULL DEFAULT '' COMMENT '识别类/传感类/运输类/控制类',
  protocols   JSON NULL COMMENT '支持的协议数组',
  capabilities JSON NULL COMMENT '能力数组 read/command/heartbeat/push',
  description VARCHAR(256) NOT NULL DEFAULT '' COMMENT '说明',
  extra       JSON NULL COMMENT '扩展字段',
  created_at  DATETIME(3) NULL,
  created_by  VARCHAR(64)  NOT NULL DEFAULT '',
  updated_by  VARCHAR(64)  NOT NULL DEFAULT '',
  PRIMARY KEY (type_id),
  UNIQUE KEY uk_devtype_code (code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='设备类型与协议能力注册表';

CREATE TABLE IF NOT EXISTS erp_device_commands (
  command_id VARCHAR(64)  NOT NULL COMMENT '命令ID',
  device_id  VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '目标设备ID',
  command    VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '命令码 moveTo/stop/readNow/reboot/setThreshold',
  params     JSON NULL COMMENT '命令参数',
  priority   VARCHAR(16)  NOT NULL DEFAULT 'normal' COMMENT 'high/normal/low',
  status     VARCHAR(32)  NOT NULL DEFAULT 'pending' COMMENT 'pending/sent/acked/failed/timeout',
  issued_at  DATETIME(3) NULL COMMENT '下发时间',
  acked_at   DATETIME(3) NULL COMMENT '设备确认时间',
  result     JSON NULL COMMENT '执行结果',
  error      VARCHAR(256) NOT NULL DEFAULT '' COMMENT '错误信息',
  extra      JSON NULL COMMENT '扩展字段',
  created_at DATETIME(3) NULL,
  created_by VARCHAR(64)  NOT NULL DEFAULT '',
  updated_by VARCHAR(64)  NOT NULL DEFAULT '',
  PRIMARY KEY (command_id),
  KEY idx_cmd_device (device_id),
  KEY idx_cmd_status (status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='设备命令下发记录';

CREATE TABLE IF NOT EXISTS erp_device_heartbeats (
  heartbeat_id VARCHAR(64)  NOT NULL COMMENT '心跳ID',
  device_id    VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '设备ID',
  status       VARCHAR(32)  NOT NULL DEFAULT 'online' COMMENT 'online/degraded/offline',
  latency_ms   BIGINT       NOT NULL DEFAULT 0 COMMENT '心跳延迟毫秒',
  metrics      JSON NULL COMMENT '设备指标(电量/信号/温度等)',
  extra        JSON NULL COMMENT '扩展字段',
  occurred_at  DATETIME(3) NULL COMMENT '心跳时间',
  created_by   VARCHAR(64)  NOT NULL DEFAULT '',
  updated_by   VARCHAR(64)  NOT NULL DEFAULT '',
  PRIMARY KEY (heartbeat_id),
  KEY idx_hb_device (device_id),
  KEY idx_hb_at (occurred_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='设备心跳记录';

-- ==========================================================================
-- v4.6.0 MES 生产执行：项目 / 工艺路线 / 工序 / 任务 / 报工 / 外协 / 成本 /
-- 机台 / 岗位 / 不良品 / 日报 / 附件 / 预警
-- ==========================================================================

CREATE TABLE IF NOT EXISTS erp_projects (
  project_id  VARCHAR(64) NOT NULL COMMENT '项目ID',
  project_no  VARCHAR(64) NOT NULL DEFAULT '' COMMENT '项目编号',
  name        VARCHAR(128) NOT NULL DEFAULT '' COMMENT '项目名称',
  customer_id VARCHAR(64) NOT NULL DEFAULT '' COMMENT '客户ID',
  manager     VARCHAR(64) NOT NULL DEFAULT '' COMMENT '项目负责人',
  status      VARCHAR(32) NOT NULL DEFAULT '进行中' COMMENT '项目状态',
  start_date  VARCHAR(32) NOT NULL DEFAULT '' COMMENT '开始日期',
  end_date    VARCHAR(32) NOT NULL DEFAULT '' COMMENT '结束日期',
  description VARCHAR(512) NOT NULL DEFAULT '' COMMENT '项目说明',
  extra       JSON NULL COMMENT '扩展字段',
  created_at  DATETIME(3) NULL,
  updated_at  DATETIME(3) NULL,
  created_by  VARCHAR(64) NOT NULL DEFAULT '',
  updated_by  VARCHAR(64) NOT NULL DEFAULT '',
  PRIMARY KEY (project_id),
  KEY idx_project_no (project_no),
  KEY idx_project_status (status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='MES 项目主数据';

CREATE TABLE IF NOT EXISTS erp_routings (
  routing_id  VARCHAR(64) NOT NULL COMMENT '工艺路线ID',
  code        VARCHAR(64) NOT NULL DEFAULT '' COMMENT '路线编码',
  name        VARCHAR(128) NOT NULL DEFAULT '' COMMENT '路线名称',
  product_id  VARCHAR(64) NOT NULL DEFAULT '' COMMENT '适用产品',
  status      VARCHAR(32) NOT NULL DEFAULT '启用' COMMENT '状态',
  description VARCHAR(512) NOT NULL DEFAULT '' COMMENT '路线说明',
  extra       JSON NULL COMMENT '扩展字段',
  created_at  DATETIME(3) NULL,
  updated_at  DATETIME(3) NULL,
  created_by  VARCHAR(64) NOT NULL DEFAULT '',
  updated_by  VARCHAR(64) NOT NULL DEFAULT '',
  PRIMARY KEY (routing_id),
  KEY idx_routing_product (product_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='MES 工艺路线';

CREATE TABLE IF NOT EXISTS erp_operations (
  operation_id VARCHAR(64) NOT NULL COMMENT '工序ID',
  code         VARCHAR(64) NOT NULL DEFAULT '' COMMENT '工序编码',
  name         VARCHAR(128) NOT NULL DEFAULT '' COMMENT '工序名称',
  routing_id   VARCHAR(64) NOT NULL DEFAULT '' COMMENT '工艺路线ID',
  work_center  VARCHAR(64) NOT NULL DEFAULT '' COMMENT '工作中心',
  seq          BIGINT NOT NULL DEFAULT 0 COMMENT '顺序',
  standard_min BIGINT NOT NULL DEFAULT 0 COMMENT '标准工时(分钟)',
  status       VARCHAR(32) NOT NULL DEFAULT '启用' COMMENT '状态',
  extra        JSON NULL COMMENT '扩展字段',
  created_at   DATETIME(3) NULL,
  updated_at   DATETIME(3) NULL,
  created_by   VARCHAR(64) NOT NULL DEFAULT '',
  updated_by   VARCHAR(64) NOT NULL DEFAULT '',
  PRIMARY KEY (operation_id),
  KEY idx_op_routing (routing_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='MES 工序定义';

CREATE TABLE IF NOT EXISTS erp_production_tasks (
  task_id      VARCHAR(64) NOT NULL COMMENT '生产任务ID',
  task_no      VARCHAR(64) NOT NULL DEFAULT '' COMMENT '任务编号',
  workorder_id VARCHAR(64) NOT NULL DEFAULT '' COMMENT '加工单ID',
  project_id   VARCHAR(64) NOT NULL DEFAULT '' COMMENT '项目ID',
  product_id   VARCHAR(64) NOT NULL DEFAULT '' COMMENT '产品ID',
  operation_id VARCHAR(64) NOT NULL DEFAULT '' COMMENT '工序ID',
  plan_qty     BIGINT NOT NULL DEFAULT 0 COMMENT '计划数量',
  actual_qty   BIGINT NOT NULL DEFAULT 0 COMMENT '实际完成数量',
  assignee     VARCHAR(64) NOT NULL DEFAULT '' COMMENT '负责人',
  status       VARCHAR(32) NOT NULL DEFAULT '待生产' COMMENT '任务状态',
  priority     VARCHAR(32) NOT NULL DEFAULT '正常' COMMENT '优先级',
  due_date     VARCHAR(32) NOT NULL DEFAULT '' COMMENT '交期',
  extra        JSON NULL COMMENT '扩展字段',
  created_at   DATETIME(3) NULL,
  updated_at   DATETIME(3) NULL,
  created_by   VARCHAR(64) NOT NULL DEFAULT '',
  updated_by   VARCHAR(64) NOT NULL DEFAULT '',
  PRIMARY KEY (task_id),
  KEY idx_task_wo (workorder_id),
  KEY idx_task_assignee (assignee),
  KEY idx_task_status (status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='MES 生产任务';

CREATE TABLE IF NOT EXISTS erp_work_reports (
  report_id    VARCHAR(64) NOT NULL COMMENT '报工ID',
  task_id      VARCHAR(64) NOT NULL DEFAULT '' COMMENT '生产任务ID',
  workorder_id VARCHAR(64) NOT NULL DEFAULT '' COMMENT '加工单ID',
  operation_id VARCHAR(64) NOT NULL DEFAULT '' COMMENT '工序ID',
  operator     VARCHAR(64) NOT NULL DEFAULT '' COMMENT '报工人',
  qty          BIGINT NOT NULL DEFAULT 0 COMMENT '报工数量',
  hours        BIGINT NOT NULL DEFAULT 0 COMMENT '工时(分钟)',
  quality_status VARCHAR(32) NOT NULL DEFAULT '合格' COMMENT '质量状态',
  device_id    VARCHAR(64) NOT NULL DEFAULT '' COMMENT '采集设备ID',
  remark       VARCHAR(512) NOT NULL DEFAULT '' COMMENT '备注',
  extra        JSON NULL COMMENT '扩展字段',
  reported_at  DATETIME(3) NULL COMMENT '报工时间',
  created_at   DATETIME(3) NULL,
  created_by   VARCHAR(64) NOT NULL DEFAULT '',
  updated_by   VARCHAR(64) NOT NULL DEFAULT '',
  PRIMARY KEY (report_id),
  KEY idx_wr_task (task_id),
  KEY idx_wr_wo (workorder_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='MES 报工记录';

CREATE TABLE IF NOT EXISTS erp_outsourcing (
  outsourcing_id VARCHAR(64) NOT NULL COMMENT '外协ID',
  code           VARCHAR(64) NOT NULL DEFAULT '' COMMENT '外协单号',
  workorder_id   VARCHAR(64) NOT NULL DEFAULT '' COMMENT '加工单ID',
  supplier       VARCHAR(128) NOT NULL DEFAULT '' COMMENT '供应商',
  process        VARCHAR(128) NOT NULL DEFAULT '' COMMENT '外协工序',
  qty            BIGINT NOT NULL DEFAULT 0 COMMENT '外协数量',
  price          BIGINT NOT NULL DEFAULT 0 COMMENT '单价(分)',
  status         VARCHAR(32) NOT NULL DEFAULT '待发出' COMMENT '状态',
  send_date      VARCHAR(32) NOT NULL DEFAULT '' COMMENT '发出日期',
  return_date    VARCHAR(32) NOT NULL DEFAULT '' COMMENT '返回日期',
  extra          JSON NULL COMMENT '扩展字段',
  created_at     DATETIME(3) NULL,
  updated_at     DATETIME(3) NULL,
  created_by     VARCHAR(64) NOT NULL DEFAULT '',
  updated_by     VARCHAR(64) NOT NULL DEFAULT '',
  PRIMARY KEY (outsourcing_id),
  KEY idx_out_wo (workorder_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='MES 外协加工';

CREATE TABLE IF NOT EXISTS erp_cost_allocations (
  cost_id        VARCHAR(64) NOT NULL COMMENT '成本分摊ID',
  workorder_id   VARCHAR(64) NOT NULL DEFAULT '' COMMENT '加工单ID',
  project_id     VARCHAR(64) NOT NULL DEFAULT '' COMMENT '项目ID',
  cost_type      VARCHAR(64) NOT NULL DEFAULT '' COMMENT '成本类型',
  amount         BIGINT NOT NULL DEFAULT 0 COMMENT '金额(分)',
  allocation_rule VARCHAR(128) NOT NULL DEFAULT '' COMMENT '分摊规则',
  remark         VARCHAR(512) NOT NULL DEFAULT '' COMMENT '备注',
  extra          JSON NULL COMMENT '扩展字段',
  created_at     DATETIME(3) NULL,
  created_by     VARCHAR(64) NOT NULL DEFAULT '',
  updated_by     VARCHAR(64) NOT NULL DEFAULT '',
  PRIMARY KEY (cost_id),
  KEY idx_cost_wo (workorder_id),
  KEY idx_cost_project (project_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='MES 成本分摊';

CREATE TABLE IF NOT EXISTS erp_machines (
  machine_id  VARCHAR(64) NOT NULL COMMENT '机台ID',
  code        VARCHAR(64) NOT NULL DEFAULT '' COMMENT '机台编码',
  name        VARCHAR(128) NOT NULL DEFAULT '' COMMENT '机台名称',
  type        VARCHAR(64) NOT NULL DEFAULT '' COMMENT '机台类型',
  work_center VARCHAR(64) NOT NULL DEFAULT '' COMMENT '工作中心',
  status      VARCHAR(32) NOT NULL DEFAULT '正常' COMMENT '状态 正常/故障/停机',
  device_id   VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联设备ID',
  capacity    BIGINT NOT NULL DEFAULT 0 COMMENT '小时产能',
  location    VARCHAR(128) NOT NULL DEFAULT '' COMMENT '安装位置',
  extra       JSON NULL COMMENT '扩展字段',
  created_at  DATETIME(3) NULL,
  updated_at  DATETIME(3) NULL,
  created_by  VARCHAR(64) NOT NULL DEFAULT '',
  updated_by  VARCHAR(64) NOT NULL DEFAULT '',
  PRIMARY KEY (machine_id),
  KEY idx_machine_status (status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='MES 机台管理';

CREATE TABLE IF NOT EXISTS erp_shift_assignments (
  assignment_id VARCHAR(64) NOT NULL COMMENT '岗位安排ID',
  shift         VARCHAR(64) NOT NULL DEFAULT '' COMMENT '班次',
  date          VARCHAR(32) NOT NULL DEFAULT '' COMMENT '日期',
  machine_id    VARCHAR(64) NOT NULL DEFAULT '' COMMENT '机台ID',
  employee_id   VARCHAR(64) NOT NULL DEFAULT '' COMMENT '员工ID',
  role          VARCHAR(64) NOT NULL DEFAULT '' COMMENT '岗位角色',
  status        VARCHAR(32) NOT NULL DEFAULT '已安排' COMMENT '状态',
  extra         JSON NULL COMMENT '扩展字段',
  created_at    DATETIME(3) NULL,
  created_by    VARCHAR(64) NOT NULL DEFAULT '',
  updated_by    VARCHAR(64) NOT NULL DEFAULT '',
  PRIMARY KEY (assignment_id),
  KEY idx_shift_date (date),
  KEY idx_shift_machine (machine_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='MES 岗位安排';

CREATE TABLE IF NOT EXISTS erp_defects (
  defect_id    VARCHAR(64) NOT NULL COMMENT '不良品ID',
  code         VARCHAR(64) NOT NULL DEFAULT '' COMMENT '不良品单号',
  workorder_id VARCHAR(64) NOT NULL DEFAULT '' COMMENT '加工单ID',
  operation_id VARCHAR(64) NOT NULL DEFAULT '' COMMENT '工序ID',
  product_id   VARCHAR(64) NOT NULL DEFAULT '' COMMENT '产品ID',
  qty          BIGINT NOT NULL DEFAULT 0 COMMENT '不良数量',
  defect_type  VARCHAR(64) NOT NULL DEFAULT '' COMMENT '不良类型',
  severity     VARCHAR(32) NOT NULL DEFAULT '一般' COMMENT '严重程度',
  handler      VARCHAR(64) NOT NULL DEFAULT '' COMMENT '处理人',
  status       VARCHAR(32) NOT NULL DEFAULT '待处理' COMMENT '处理状态',
  remark       VARCHAR(512) NOT NULL DEFAULT '' COMMENT '备注',
  extra        JSON NULL COMMENT '扩展字段',
  created_at   DATETIME(3) NULL,
  updated_at   DATETIME(3) NULL,
  created_by   VARCHAR(64) NOT NULL DEFAULT '',
  updated_by   VARCHAR(64) NOT NULL DEFAULT '',
  PRIMARY KEY (defect_id),
  KEY idx_defect_wo (workorder_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='MES 不良品记录';

CREATE TABLE IF NOT EXISTS erp_daily_reports (
  report_id      VARCHAR(64) NOT NULL COMMENT '日报ID',
  report_date    VARCHAR(32) NOT NULL DEFAULT '' COMMENT '报告日期',
  workshop       VARCHAR(64) NOT NULL DEFAULT '' COMMENT '车间',
  reporter       VARCHAR(64) NOT NULL DEFAULT '' COMMENT '填报人',
  plan_qty       BIGINT NOT NULL DEFAULT 0 COMMENT '计划数量',
  actual_qty     BIGINT NOT NULL DEFAULT 0 COMMENT '实际数量',
  qualified_qty  BIGINT NOT NULL DEFAULT 0 COMMENT '合格数量',
  defect_qty     BIGINT NOT NULL DEFAULT 0 COMMENT '不良数量',
  issues         VARCHAR(512) NOT NULL DEFAULT '' COMMENT '异常问题',
  tomorrow_plan  VARCHAR(512) NOT NULL DEFAULT '' COMMENT '明日计划',
  extra          JSON NULL COMMENT '扩展字段',
  created_at     DATETIME(3) NULL,
  created_by     VARCHAR(64) NOT NULL DEFAULT '',
  updated_by     VARCHAR(64) NOT NULL DEFAULT '',
  PRIMARY KEY (report_id),
  KEY idx_daily_date (report_date)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='MES 工作日报';

CREATE TABLE IF NOT EXISTS erp_operation_attachments (
  attachment_id VARCHAR(64) NOT NULL COMMENT '附件ID',
  operation_id  VARCHAR(64) NOT NULL DEFAULT '' COMMENT '工序ID',
  file_name     VARCHAR(256) NOT NULL DEFAULT '' COMMENT '文件名',
  file_url      VARCHAR(512) NOT NULL DEFAULT '' COMMENT '文件地址',
  file_type     VARCHAR(64) NOT NULL DEFAULT '' COMMENT '文件类型',
  file_size     BIGINT NOT NULL DEFAULT 0 COMMENT '文件大小(字节)',
  extra         JSON NULL COMMENT '扩展字段',
  created_at    DATETIME(3) NULL,
  created_by    VARCHAR(64) NOT NULL DEFAULT '',
  updated_by    VARCHAR(64) NOT NULL DEFAULT '',
  PRIMARY KEY (attachment_id),
  KEY idx_att_operation (operation_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='MES 工序附件';

CREATE TABLE IF NOT EXISTS erp_alerts (
  alert_id    VARCHAR(64) NOT NULL COMMENT '预警ID',
  type        VARCHAR(64) NOT NULL DEFAULT '' COMMENT '预警类型',
  level       VARCHAR(32) NOT NULL DEFAULT '中' COMMENT '级别 高/中/低',
  title       VARCHAR(256) NOT NULL DEFAULT '' COMMENT '预警标题',
  content     VARCHAR(512) NOT NULL DEFAULT '' COMMENT '预警内容',
  ref_type    VARCHAR(64) NOT NULL DEFAULT '' COMMENT '来源类型',
  ref_id      VARCHAR(64) NOT NULL DEFAULT '' COMMENT '来源单据',
  status      VARCHAR(32) NOT NULL DEFAULT '未处理' COMMENT '处理状态',
  handler     VARCHAR(64) NOT NULL DEFAULT '' COMMENT '处理人',
  extra       JSON NULL COMMENT '扩展字段',
  created_at  DATETIME(3) NULL,
  handled_at  DATETIME(3) NULL,
  created_by  VARCHAR(64) NOT NULL DEFAULT '',
  updated_by  VARCHAR(64) NOT NULL DEFAULT '',
  PRIMARY KEY (alert_id),
  KEY idx_alert_status (status),
  KEY idx_alert_level (level)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='MES 预警中心';

-- ---------------------------- v4.7 飞书连接器：入站消息（message_id 幂等）----------------------------
CREATE TABLE IF NOT EXISTS erp_feishu_messages (
  message_id     VARCHAR(128) NOT NULL COMMENT '飞书消息ID（幂等键）',
  root_id        VARCHAR(128) NOT NULL DEFAULT '' COMMENT '根消息ID',
  parent_id      VARCHAR(128) NOT NULL DEFAULT '' COMMENT '父消息ID',
  chat_id        VARCHAR(128) NOT NULL DEFAULT '' COMMENT '会话ID（群 oc_ / 单聊 ou_）',
  chat_type      VARCHAR(32)  NOT NULL DEFAULT '' COMMENT 'p2p / group',
  message_type   VARCHAR(32)  NOT NULL DEFAULT '' COMMENT 'text / image / file 等',
  sender_id      VARCHAR(128) NOT NULL DEFAULT '' COMMENT '发送人 user_id',
  sender_type    VARCHAR(32)  NOT NULL DEFAULT '' COMMENT 'user / app',
  sender_open_id VARCHAR(128) NOT NULL DEFAULT '' COMMENT '发送人 open_id',
  tenant_key     VARCHAR(128) NOT NULL DEFAULT '' COMMENT '租户key',
  content        TEXT NULL COMMENT '原始消息 content（飞书JSON）',
  text           TEXT NULL COMMENT '提取后的纯文本',
  create_time    VARCHAR(32)  NOT NULL DEFAULT '' COMMENT '飞书事件时间戳',
  event_id       VARCHAR(128) NOT NULL DEFAULT '' COMMENT '事件ID',
  request_id     VARCHAR(128) NOT NULL DEFAULT '' COMMENT '请求ID',
  app_id         VARCHAR(128) NOT NULL DEFAULT '' COMMENT '应用AppID',
  bot_name       VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '机器人别名',
  received_at    VARCHAR(32)  NOT NULL DEFAULT '' COMMENT '接收时间ISO',
  status         VARCHAR(32)  NOT NULL DEFAULT 'received' COMMENT 'received/forwarded/ignored/failed',
  error          VARCHAR(512) NOT NULL DEFAULT '' COMMENT '处理错误',
  extra          JSON NULL COMMENT '扩展字段（存储层通用列）',
  created_at     DATETIME(3) NULL,
  updated_at     DATETIME(3) NULL,
  created_by     VARCHAR(64)  NOT NULL DEFAULT '',
  updated_by     VARCHAR(64)  NOT NULL DEFAULT '',
  PRIMARY KEY (message_id),
  KEY idx_feishu_chat (chat_id),
  KEY idx_feishu_status (status),
  KEY idx_feishu_received (received_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='飞书连接器入站消息';

-- ===== 50轮优化能力表（生成脚本维护）=====

CREATE TABLE IF NOT EXISTS erp_org_companies (
  org_companie_id                  VARCHAR(64) NOT NULL COMMENT '主键',
  code                             VARCHAR(64) NOT NULL DEFAULT '' COMMENT '编码',
  name                             VARCHAR(128) NOT NULL DEFAULT '' COMMENT '名称',
  status                           VARCHAR(32) NOT NULL DEFAULT '正常' COMMENT '状态',
  qty                              BIGINT NOT NULL DEFAULT 0 COMMENT '数量/值',
  amount                           BIGINT NOT NULL DEFAULT 0 COMMENT '金额(分)',
  ref_id                           VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联ID',
  ref_type                         VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联类型',
  plan_date                        VARCHAR(32) NOT NULL DEFAULT '' COMMENT '计划日期',
  owner                            VARCHAR(64) NOT NULL DEFAULT '' COMMENT '负责人',
  round_no                         INT NOT NULL DEFAULT 0 COMMENT '优化轮次',
  extra                            JSON NULL COMMENT '扩展字段',
  created_at                       DATETIME(3) NULL,
  updated_at                       DATETIME(3) NULL,
  created_by                       VARCHAR(64) NOT NULL DEFAULT '',
  updated_by                       VARCHAR(64) NOT NULL DEFAULT '',
  PRIMARY KEY (org_companie_id),
  KEY idx_org_companies_status (status), KEY idx_org_companies_ref (ref_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='公司主数据';

CREATE TABLE IF NOT EXISTS erp_org_plants (
  org_plant_id                     VARCHAR(64) NOT NULL COMMENT '主键',
  code                             VARCHAR(64) NOT NULL DEFAULT '' COMMENT '编码',
  name                             VARCHAR(128) NOT NULL DEFAULT '' COMMENT '名称',
  status                           VARCHAR(32) NOT NULL DEFAULT '正常' COMMENT '状态',
  qty                              BIGINT NOT NULL DEFAULT 0 COMMENT '数量/值',
  amount                           BIGINT NOT NULL DEFAULT 0 COMMENT '金额(分)',
  ref_id                           VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联ID',
  ref_type                         VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联类型',
  plan_date                        VARCHAR(32) NOT NULL DEFAULT '' COMMENT '计划日期',
  owner                            VARCHAR(64) NOT NULL DEFAULT '' COMMENT '负责人',
  round_no                         INT NOT NULL DEFAULT 0 COMMENT '优化轮次',
  extra                            JSON NULL COMMENT '扩展字段',
  created_at                       DATETIME(3) NULL,
  updated_at                       DATETIME(3) NULL,
  created_by                       VARCHAR(64) NOT NULL DEFAULT '',
  updated_by                       VARCHAR(64) NOT NULL DEFAULT '',
  PRIMARY KEY (org_plant_id),
  KEY idx_org_plants_status (status), KEY idx_org_plants_ref (ref_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='工厂主数据';

CREATE TABLE IF NOT EXISTS erp_storage_locations (
  storage_location_id              VARCHAR(64) NOT NULL COMMENT '主键',
  code                             VARCHAR(64) NOT NULL DEFAULT '' COMMENT '编码',
  name                             VARCHAR(128) NOT NULL DEFAULT '' COMMENT '名称',
  status                           VARCHAR(32) NOT NULL DEFAULT '正常' COMMENT '状态',
  qty                              BIGINT NOT NULL DEFAULT 0 COMMENT '数量/值',
  amount                           BIGINT NOT NULL DEFAULT 0 COMMENT '金额(分)',
  ref_id                           VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联ID',
  ref_type                         VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联类型',
  plan_date                        VARCHAR(32) NOT NULL DEFAULT '' COMMENT '计划日期',
  owner                            VARCHAR(64) NOT NULL DEFAULT '' COMMENT '负责人',
  round_no                         INT NOT NULL DEFAULT 0 COMMENT '优化轮次',
  extra                            JSON NULL COMMENT '扩展字段',
  created_at                       DATETIME(3) NULL,
  updated_at                       DATETIME(3) NULL,
  created_by                       VARCHAR(64) NOT NULL DEFAULT '',
  updated_by                       VARCHAR(64) NOT NULL DEFAULT '',
  PRIMARY KEY (storage_location_id),
  KEY idx_storage_locations_status (status), KEY idx_storage_locations_ref (ref_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='库存地点';

CREATE TABLE IF NOT EXISTS erp_material_groups (
  material_group_id                VARCHAR(64) NOT NULL COMMENT '主键',
  code                             VARCHAR(64) NOT NULL DEFAULT '' COMMENT '编码',
  name                             VARCHAR(128) NOT NULL DEFAULT '' COMMENT '名称',
  status                           VARCHAR(32) NOT NULL DEFAULT '正常' COMMENT '状态',
  qty                              BIGINT NOT NULL DEFAULT 0 COMMENT '数量/值',
  amount                           BIGINT NOT NULL DEFAULT 0 COMMENT '金额(分)',
  ref_id                           VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联ID',
  ref_type                         VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联类型',
  plan_date                        VARCHAR(32) NOT NULL DEFAULT '' COMMENT '计划日期',
  owner                            VARCHAR(64) NOT NULL DEFAULT '' COMMENT '负责人',
  round_no                         INT NOT NULL DEFAULT 0 COMMENT '优化轮次',
  extra                            JSON NULL COMMENT '扩展字段',
  created_at                       DATETIME(3) NULL,
  updated_at                       DATETIME(3) NULL,
  created_by                       VARCHAR(64) NOT NULL DEFAULT '',
  updated_by                       VARCHAR(64) NOT NULL DEFAULT '',
  PRIMARY KEY (material_group_id),
  KEY idx_material_groups_status (status), KEY idx_material_groups_ref (ref_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='物料组';

CREATE TABLE IF NOT EXISTS erp_item_masters (
  item_master_id                   VARCHAR(64) NOT NULL COMMENT '主键',
  code                             VARCHAR(64) NOT NULL DEFAULT '' COMMENT '编码',
  name                             VARCHAR(128) NOT NULL DEFAULT '' COMMENT '名称',
  status                           VARCHAR(32) NOT NULL DEFAULT '正常' COMMENT '状态',
  qty                              BIGINT NOT NULL DEFAULT 0 COMMENT '数量/值',
  amount                           BIGINT NOT NULL DEFAULT 0 COMMENT '金额(分)',
  ref_id                           VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联ID',
  ref_type                         VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联类型',
  plan_date                        VARCHAR(32) NOT NULL DEFAULT '' COMMENT '计划日期',
  owner                            VARCHAR(64) NOT NULL DEFAULT '' COMMENT '负责人',
  round_no                         INT NOT NULL DEFAULT 0 COMMENT '优化轮次',
  extra                            JSON NULL COMMENT '扩展字段',
  created_at                       DATETIME(3) NULL,
  updated_at                       DATETIME(3) NULL,
  created_by                       VARCHAR(64) NOT NULL DEFAULT '',
  updated_by                       VARCHAR(64) NOT NULL DEFAULT '',
  PRIMARY KEY (item_master_id),
  KEY idx_item_masters_status (status), KEY idx_item_masters_ref (ref_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='物料主数据';

CREATE TABLE IF NOT EXISTS erp_uoms (
  uom_id                           VARCHAR(64) NOT NULL COMMENT '主键',
  code                             VARCHAR(64) NOT NULL DEFAULT '' COMMENT '编码',
  name                             VARCHAR(128) NOT NULL DEFAULT '' COMMENT '名称',
  status                           VARCHAR(32) NOT NULL DEFAULT '正常' COMMENT '状态',
  qty                              BIGINT NOT NULL DEFAULT 0 COMMENT '数量/值',
  amount                           BIGINT NOT NULL DEFAULT 0 COMMENT '金额(分)',
  ref_id                           VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联ID',
  ref_type                         VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联类型',
  plan_date                        VARCHAR(32) NOT NULL DEFAULT '' COMMENT '计划日期',
  owner                            VARCHAR(64) NOT NULL DEFAULT '' COMMENT '负责人',
  round_no                         INT NOT NULL DEFAULT 0 COMMENT '优化轮次',
  extra                            JSON NULL COMMENT '扩展字段',
  created_at                       DATETIME(3) NULL,
  updated_at                       DATETIME(3) NULL,
  created_by                       VARCHAR(64) NOT NULL DEFAULT '',
  updated_by                       VARCHAR(64) NOT NULL DEFAULT '',
  PRIMARY KEY (uom_id),
  KEY idx_uoms_status (status), KEY idx_uoms_ref (ref_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='计量单位';

CREATE TABLE IF NOT EXISTS erp_item_uom_conversions (
  item_uom_conversion_id           VARCHAR(64) NOT NULL COMMENT '主键',
  code                             VARCHAR(64) NOT NULL DEFAULT '' COMMENT '编码',
  name                             VARCHAR(128) NOT NULL DEFAULT '' COMMENT '名称',
  status                           VARCHAR(32) NOT NULL DEFAULT '正常' COMMENT '状态',
  qty                              BIGINT NOT NULL DEFAULT 0 COMMENT '数量/值',
  amount                           BIGINT NOT NULL DEFAULT 0 COMMENT '金额(分)',
  ref_id                           VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联ID',
  ref_type                         VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联类型',
  plan_date                        VARCHAR(32) NOT NULL DEFAULT '' COMMENT '计划日期',
  owner                            VARCHAR(64) NOT NULL DEFAULT '' COMMENT '负责人',
  round_no                         INT NOT NULL DEFAULT 0 COMMENT '优化轮次',
  extra                            JSON NULL COMMENT '扩展字段',
  created_at                       DATETIME(3) NULL,
  updated_at                       DATETIME(3) NULL,
  created_by                       VARCHAR(64) NOT NULL DEFAULT '',
  updated_by                       VARCHAR(64) NOT NULL DEFAULT '',
  PRIMARY KEY (item_uom_conversion_id),
  KEY idx_item_uom_conversions_status (status), KEY idx_item_uom_conversions_ref (ref_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='单位换算';

CREATE TABLE IF NOT EXISTS erp_work_calendars (
  work_calendar_id                 VARCHAR(64) NOT NULL COMMENT '主键',
  code                             VARCHAR(64) NOT NULL DEFAULT '' COMMENT '编码',
  name                             VARCHAR(128) NOT NULL DEFAULT '' COMMENT '名称',
  status                           VARCHAR(32) NOT NULL DEFAULT '正常' COMMENT '状态',
  qty                              BIGINT NOT NULL DEFAULT 0 COMMENT '数量/值',
  amount                           BIGINT NOT NULL DEFAULT 0 COMMENT '金额(分)',
  ref_id                           VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联ID',
  ref_type                         VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联类型',
  plan_date                        VARCHAR(32) NOT NULL DEFAULT '' COMMENT '计划日期',
  owner                            VARCHAR(64) NOT NULL DEFAULT '' COMMENT '负责人',
  round_no                         INT NOT NULL DEFAULT 0 COMMENT '优化轮次',
  extra                            JSON NULL COMMENT '扩展字段',
  created_at                       DATETIME(3) NULL,
  updated_at                       DATETIME(3) NULL,
  created_by                       VARCHAR(64) NOT NULL DEFAULT '',
  updated_by                       VARCHAR(64) NOT NULL DEFAULT '',
  PRIMARY KEY (work_calendar_id),
  KEY idx_work_calendars_status (status), KEY idx_work_calendars_ref (ref_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='工厂日历';

CREATE TABLE IF NOT EXISTS erp_shift_definitions (
  shift_definition_id              VARCHAR(64) NOT NULL COMMENT '主键',
  code                             VARCHAR(64) NOT NULL DEFAULT '' COMMENT '编码',
  name                             VARCHAR(128) NOT NULL DEFAULT '' COMMENT '名称',
  status                           VARCHAR(32) NOT NULL DEFAULT '正常' COMMENT '状态',
  qty                              BIGINT NOT NULL DEFAULT 0 COMMENT '数量/值',
  amount                           BIGINT NOT NULL DEFAULT 0 COMMENT '金额(分)',
  ref_id                           VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联ID',
  ref_type                         VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联类型',
  plan_date                        VARCHAR(32) NOT NULL DEFAULT '' COMMENT '计划日期',
  owner                            VARCHAR(64) NOT NULL DEFAULT '' COMMENT '负责人',
  round_no                         INT NOT NULL DEFAULT 0 COMMENT '优化轮次',
  extra                            JSON NULL COMMENT '扩展字段',
  created_at                       DATETIME(3) NULL,
  updated_at                       DATETIME(3) NULL,
  created_by                       VARCHAR(64) NOT NULL DEFAULT '',
  updated_by                       VARCHAR(64) NOT NULL DEFAULT '',
  PRIMARY KEY (shift_definition_id),
  KEY idx_shift_definitions_status (status), KEY idx_shift_definitions_ref (ref_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='班次定义';

CREATE TABLE IF NOT EXISTS erp_work_centers (
  work_center_id                   VARCHAR(64) NOT NULL COMMENT '主键',
  code                             VARCHAR(64) NOT NULL DEFAULT '' COMMENT '编码',
  name                             VARCHAR(128) NOT NULL DEFAULT '' COMMENT '名称',
  status                           VARCHAR(32) NOT NULL DEFAULT '正常' COMMENT '状态',
  qty                              BIGINT NOT NULL DEFAULT 0 COMMENT '数量/值',
  amount                           BIGINT NOT NULL DEFAULT 0 COMMENT '金额(分)',
  ref_id                           VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联ID',
  ref_type                         VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联类型',
  plan_date                        VARCHAR(32) NOT NULL DEFAULT '' COMMENT '计划日期',
  owner                            VARCHAR(64) NOT NULL DEFAULT '' COMMENT '负责人',
  round_no                         INT NOT NULL DEFAULT 0 COMMENT '优化轮次',
  extra                            JSON NULL COMMENT '扩展字段',
  created_at                       DATETIME(3) NULL,
  updated_at                       DATETIME(3) NULL,
  created_by                       VARCHAR(64) NOT NULL DEFAULT '',
  updated_by                       VARCHAR(64) NOT NULL DEFAULT '',
  PRIMARY KEY (work_center_id),
  KEY idx_work_centers_status (status), KEY idx_work_centers_ref (ref_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='工作中心';

CREATE TABLE IF NOT EXISTS erp_routing_headers (
  routing_header_id                VARCHAR(64) NOT NULL COMMENT '主键',
  code                             VARCHAR(64) NOT NULL DEFAULT '' COMMENT '编码',
  name                             VARCHAR(128) NOT NULL DEFAULT '' COMMENT '名称',
  status                           VARCHAR(32) NOT NULL DEFAULT '正常' COMMENT '状态',
  qty                              BIGINT NOT NULL DEFAULT 0 COMMENT '数量/值',
  amount                           BIGINT NOT NULL DEFAULT 0 COMMENT '金额(分)',
  ref_id                           VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联ID',
  ref_type                         VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联类型',
  plan_date                        VARCHAR(32) NOT NULL DEFAULT '' COMMENT '计划日期',
  owner                            VARCHAR(64) NOT NULL DEFAULT '' COMMENT '负责人',
  round_no                         INT NOT NULL DEFAULT 0 COMMENT '优化轮次',
  extra                            JSON NULL COMMENT '扩展字段',
  created_at                       DATETIME(3) NULL,
  updated_at                       DATETIME(3) NULL,
  created_by                       VARCHAR(64) NOT NULL DEFAULT '',
  updated_by                       VARCHAR(64) NOT NULL DEFAULT '',
  PRIMARY KEY (routing_header_id),
  KEY idx_routing_headers_status (status), KEY idx_routing_headers_ref (ref_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='工艺路线';

CREATE TABLE IF NOT EXISTS erp_routing_operations (
  routing_operation_id             VARCHAR(64) NOT NULL COMMENT '主键',
  code                             VARCHAR(64) NOT NULL DEFAULT '' COMMENT '编码',
  name                             VARCHAR(128) NOT NULL DEFAULT '' COMMENT '名称',
  status                           VARCHAR(32) NOT NULL DEFAULT '正常' COMMENT '状态',
  qty                              BIGINT NOT NULL DEFAULT 0 COMMENT '数量/值',
  amount                           BIGINT NOT NULL DEFAULT 0 COMMENT '金额(分)',
  ref_id                           VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联ID',
  ref_type                         VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联类型',
  plan_date                        VARCHAR(32) NOT NULL DEFAULT '' COMMENT '计划日期',
  owner                            VARCHAR(64) NOT NULL DEFAULT '' COMMENT '负责人',
  round_no                         INT NOT NULL DEFAULT 0 COMMENT '优化轮次',
  extra                            JSON NULL COMMENT '扩展字段',
  created_at                       DATETIME(3) NULL,
  updated_at                       DATETIME(3) NULL,
  created_by                       VARCHAR(64) NOT NULL DEFAULT '',
  updated_by                       VARCHAR(64) NOT NULL DEFAULT '',
  PRIMARY KEY (routing_operation_id),
  KEY idx_routing_operations_status (status), KEY idx_routing_operations_ref (ref_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='工艺工序';

CREATE TABLE IF NOT EXISTS erp_bom_versions (
  bom_version_id                   VARCHAR(64) NOT NULL COMMENT '主键',
  code                             VARCHAR(64) NOT NULL DEFAULT '' COMMENT '编码',
  name                             VARCHAR(128) NOT NULL DEFAULT '' COMMENT '名称',
  status                           VARCHAR(32) NOT NULL DEFAULT '正常' COMMENT '状态',
  qty                              BIGINT NOT NULL DEFAULT 0 COMMENT '数量/值',
  amount                           BIGINT NOT NULL DEFAULT 0 COMMENT '金额(分)',
  ref_id                           VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联ID',
  ref_type                         VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联类型',
  plan_date                        VARCHAR(32) NOT NULL DEFAULT '' COMMENT '计划日期',
  owner                            VARCHAR(64) NOT NULL DEFAULT '' COMMENT '负责人',
  round_no                         INT NOT NULL DEFAULT 0 COMMENT '优化轮次',
  extra                            JSON NULL COMMENT '扩展字段',
  created_at                       DATETIME(3) NULL,
  updated_at                       DATETIME(3) NULL,
  created_by                       VARCHAR(64) NOT NULL DEFAULT '',
  updated_by                       VARCHAR(64) NOT NULL DEFAULT '',
  PRIMARY KEY (bom_version_id),
  KEY idx_bom_versions_status (status), KEY idx_bom_versions_ref (ref_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='BOM版本';

CREATE TABLE IF NOT EXISTS erp_bom_substitutes (
  bom_substitute_id                VARCHAR(64) NOT NULL COMMENT '主键',
  code                             VARCHAR(64) NOT NULL DEFAULT '' COMMENT '编码',
  name                             VARCHAR(128) NOT NULL DEFAULT '' COMMENT '名称',
  status                           VARCHAR(32) NOT NULL DEFAULT '正常' COMMENT '状态',
  qty                              BIGINT NOT NULL DEFAULT 0 COMMENT '数量/值',
  amount                           BIGINT NOT NULL DEFAULT 0 COMMENT '金额(分)',
  ref_id                           VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联ID',
  ref_type                         VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联类型',
  plan_date                        VARCHAR(32) NOT NULL DEFAULT '' COMMENT '计划日期',
  owner                            VARCHAR(64) NOT NULL DEFAULT '' COMMENT '负责人',
  round_no                         INT NOT NULL DEFAULT 0 COMMENT '优化轮次',
  extra                            JSON NULL COMMENT '扩展字段',
  created_at                       DATETIME(3) NULL,
  updated_at                       DATETIME(3) NULL,
  created_by                       VARCHAR(64) NOT NULL DEFAULT '',
  updated_by                       VARCHAR(64) NOT NULL DEFAULT '',
  PRIMARY KEY (bom_substitute_id),
  KEY idx_bom_substitutes_status (status), KEY idx_bom_substitutes_ref (ref_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='BOM替代料';

CREATE TABLE IF NOT EXISTS erp_price_lists (
  price_list_id                    VARCHAR(64) NOT NULL COMMENT '主键',
  code                             VARCHAR(64) NOT NULL DEFAULT '' COMMENT '编码',
  name                             VARCHAR(128) NOT NULL DEFAULT '' COMMENT '名称',
  status                           VARCHAR(32) NOT NULL DEFAULT '正常' COMMENT '状态',
  qty                              BIGINT NOT NULL DEFAULT 0 COMMENT '数量/值',
  amount                           BIGINT NOT NULL DEFAULT 0 COMMENT '金额(分)',
  ref_id                           VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联ID',
  ref_type                         VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联类型',
  plan_date                        VARCHAR(32) NOT NULL DEFAULT '' COMMENT '计划日期',
  owner                            VARCHAR(64) NOT NULL DEFAULT '' COMMENT '负责人',
  round_no                         INT NOT NULL DEFAULT 0 COMMENT '优化轮次',
  extra                            JSON NULL COMMENT '扩展字段',
  created_at                       DATETIME(3) NULL,
  updated_at                       DATETIME(3) NULL,
  created_by                       VARCHAR(64) NOT NULL DEFAULT '',
  updated_by                       VARCHAR(64) NOT NULL DEFAULT '',
  PRIMARY KEY (price_list_id),
  KEY idx_price_lists_status (status), KEY idx_price_lists_ref (ref_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='价目表';

CREATE TABLE IF NOT EXISTS erp_price_list_items (
  price_list_item_id               VARCHAR(64) NOT NULL COMMENT '主键',
  code                             VARCHAR(64) NOT NULL DEFAULT '' COMMENT '编码',
  name                             VARCHAR(128) NOT NULL DEFAULT '' COMMENT '名称',
  status                           VARCHAR(32) NOT NULL DEFAULT '正常' COMMENT '状态',
  qty                              BIGINT NOT NULL DEFAULT 0 COMMENT '数量/值',
  amount                           BIGINT NOT NULL DEFAULT 0 COMMENT '金额(分)',
  ref_id                           VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联ID',
  ref_type                         VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联类型',
  plan_date                        VARCHAR(32) NOT NULL DEFAULT '' COMMENT '计划日期',
  owner                            VARCHAR(64) NOT NULL DEFAULT '' COMMENT '负责人',
  round_no                         INT NOT NULL DEFAULT 0 COMMENT '优化轮次',
  extra                            JSON NULL COMMENT '扩展字段',
  created_at                       DATETIME(3) NULL,
  updated_at                       DATETIME(3) NULL,
  created_by                       VARCHAR(64) NOT NULL DEFAULT '',
  updated_by                       VARCHAR(64) NOT NULL DEFAULT '',
  PRIMARY KEY (price_list_item_id),
  KEY idx_price_list_items_status (status), KEY idx_price_list_items_ref (ref_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='价目表行';

CREATE TABLE IF NOT EXISTS erp_customer_price_groups (
  customer_price_group_id          VARCHAR(64) NOT NULL COMMENT '主键',
  code                             VARCHAR(64) NOT NULL DEFAULT '' COMMENT '编码',
  name                             VARCHAR(128) NOT NULL DEFAULT '' COMMENT '名称',
  status                           VARCHAR(32) NOT NULL DEFAULT '正常' COMMENT '状态',
  qty                              BIGINT NOT NULL DEFAULT 0 COMMENT '数量/值',
  amount                           BIGINT NOT NULL DEFAULT 0 COMMENT '金额(分)',
  ref_id                           VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联ID',
  ref_type                         VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联类型',
  plan_date                        VARCHAR(32) NOT NULL DEFAULT '' COMMENT '计划日期',
  owner                            VARCHAR(64) NOT NULL DEFAULT '' COMMENT '负责人',
  round_no                         INT NOT NULL DEFAULT 0 COMMENT '优化轮次',
  extra                            JSON NULL COMMENT '扩展字段',
  created_at                       DATETIME(3) NULL,
  updated_at                       DATETIME(3) NULL,
  created_by                       VARCHAR(64) NOT NULL DEFAULT '',
  updated_by                       VARCHAR(64) NOT NULL DEFAULT '',
  PRIMARY KEY (customer_price_group_id),
  KEY idx_customer_price_groups_status (status), KEY idx_customer_price_groups_ref (ref_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='客户价格组';

CREATE TABLE IF NOT EXISTS erp_atp_results (
  atp_result_id                    VARCHAR(64) NOT NULL COMMENT '主键',
  code                             VARCHAR(64) NOT NULL DEFAULT '' COMMENT '编码',
  name                             VARCHAR(128) NOT NULL DEFAULT '' COMMENT '名称',
  status                           VARCHAR(32) NOT NULL DEFAULT '正常' COMMENT '状态',
  qty                              BIGINT NOT NULL DEFAULT 0 COMMENT '数量/值',
  amount                           BIGINT NOT NULL DEFAULT 0 COMMENT '金额(分)',
  ref_id                           VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联ID',
  ref_type                         VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联类型',
  plan_date                        VARCHAR(32) NOT NULL DEFAULT '' COMMENT '计划日期',
  owner                            VARCHAR(64) NOT NULL DEFAULT '' COMMENT '负责人',
  round_no                         INT NOT NULL DEFAULT 0 COMMENT '优化轮次',
  extra                            JSON NULL COMMENT '扩展字段',
  created_at                       DATETIME(3) NULL,
  updated_at                       DATETIME(3) NULL,
  created_by                       VARCHAR(64) NOT NULL DEFAULT '',
  updated_by                       VARCHAR(64) NOT NULL DEFAULT '',
  PRIMARY KEY (atp_result_id),
  KEY idx_atp_results_status (status), KEY idx_atp_results_ref (ref_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='ATP可承诺结果';

CREATE TABLE IF NOT EXISTS erp_reservations (
  reservation_id                   VARCHAR(64) NOT NULL COMMENT '主键',
  code                             VARCHAR(64) NOT NULL DEFAULT '' COMMENT '编码',
  name                             VARCHAR(128) NOT NULL DEFAULT '' COMMENT '名称',
  status                           VARCHAR(32) NOT NULL DEFAULT '正常' COMMENT '状态',
  qty                              BIGINT NOT NULL DEFAULT 0 COMMENT '数量/值',
  amount                           BIGINT NOT NULL DEFAULT 0 COMMENT '金额(分)',
  ref_id                           VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联ID',
  ref_type                         VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联类型',
  plan_date                        VARCHAR(32) NOT NULL DEFAULT '' COMMENT '计划日期',
  owner                            VARCHAR(64) NOT NULL DEFAULT '' COMMENT '负责人',
  round_no                         INT NOT NULL DEFAULT 0 COMMENT '优化轮次',
  extra                            JSON NULL COMMENT '扩展字段',
  created_at                       DATETIME(3) NULL,
  updated_at                       DATETIME(3) NULL,
  created_by                       VARCHAR(64) NOT NULL DEFAULT '',
  updated_by                       VARCHAR(64) NOT NULL DEFAULT '',
  PRIMARY KEY (reservation_id),
  KEY idx_reservations_status (status), KEY idx_reservations_ref (ref_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='库存预留';

CREATE TABLE IF NOT EXISTS erp_credit_checks (
  credit_check_id                  VARCHAR(64) NOT NULL COMMENT '主键',
  code                             VARCHAR(64) NOT NULL DEFAULT '' COMMENT '编码',
  name                             VARCHAR(128) NOT NULL DEFAULT '' COMMENT '名称',
  status                           VARCHAR(32) NOT NULL DEFAULT '正常' COMMENT '状态',
  qty                              BIGINT NOT NULL DEFAULT 0 COMMENT '数量/值',
  amount                           BIGINT NOT NULL DEFAULT 0 COMMENT '金额(分)',
  ref_id                           VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联ID',
  ref_type                         VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联类型',
  plan_date                        VARCHAR(32) NOT NULL DEFAULT '' COMMENT '计划日期',
  owner                            VARCHAR(64) NOT NULL DEFAULT '' COMMENT '负责人',
  round_no                         INT NOT NULL DEFAULT 0 COMMENT '优化轮次',
  extra                            JSON NULL COMMENT '扩展字段',
  created_at                       DATETIME(3) NULL,
  updated_at                       DATETIME(3) NULL,
  created_by                       VARCHAR(64) NOT NULL DEFAULT '',
  updated_by                       VARCHAR(64) NOT NULL DEFAULT '',
  PRIMARY KEY (credit_check_id),
  KEY idx_credit_checks_status (status), KEY idx_credit_checks_ref (ref_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='信用检查记录';

CREATE TABLE IF NOT EXISTS erp_sales_order_revisions (
  sales_order_revision_id          VARCHAR(64) NOT NULL COMMENT '主键',
  code                             VARCHAR(64) NOT NULL DEFAULT '' COMMENT '编码',
  name                             VARCHAR(128) NOT NULL DEFAULT '' COMMENT '名称',
  status                           VARCHAR(32) NOT NULL DEFAULT '正常' COMMENT '状态',
  qty                              BIGINT NOT NULL DEFAULT 0 COMMENT '数量/值',
  amount                           BIGINT NOT NULL DEFAULT 0 COMMENT '金额(分)',
  ref_id                           VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联ID',
  ref_type                         VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联类型',
  plan_date                        VARCHAR(32) NOT NULL DEFAULT '' COMMENT '计划日期',
  owner                            VARCHAR(64) NOT NULL DEFAULT '' COMMENT '负责人',
  round_no                         INT NOT NULL DEFAULT 0 COMMENT '优化轮次',
  extra                            JSON NULL COMMENT '扩展字段',
  created_at                       DATETIME(3) NULL,
  updated_at                       DATETIME(3) NULL,
  created_by                       VARCHAR(64) NOT NULL DEFAULT '',
  updated_by                       VARCHAR(64) NOT NULL DEFAULT '',
  PRIMARY KEY (sales_order_revision_id),
  KEY idx_sales_order_revisions_status (status), KEY idx_sales_order_revisions_ref (ref_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='销售订单版本';

CREATE TABLE IF NOT EXISTS erp_mrp_runs (
  mrp_run_id                       VARCHAR(64) NOT NULL COMMENT '主键',
  code                             VARCHAR(64) NOT NULL DEFAULT '' COMMENT '编码',
  name                             VARCHAR(128) NOT NULL DEFAULT '' COMMENT '名称',
  status                           VARCHAR(32) NOT NULL DEFAULT '正常' COMMENT '状态',
  qty                              BIGINT NOT NULL DEFAULT 0 COMMENT '数量/值',
  amount                           BIGINT NOT NULL DEFAULT 0 COMMENT '金额(分)',
  ref_id                           VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联ID',
  ref_type                         VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联类型',
  plan_date                        VARCHAR(32) NOT NULL DEFAULT '' COMMENT '计划日期',
  owner                            VARCHAR(64) NOT NULL DEFAULT '' COMMENT '负责人',
  round_no                         INT NOT NULL DEFAULT 0 COMMENT '优化轮次',
  extra                            JSON NULL COMMENT '扩展字段',
  created_at                       DATETIME(3) NULL,
  updated_at                       DATETIME(3) NULL,
  created_by                       VARCHAR(64) NOT NULL DEFAULT '',
  updated_by                       VARCHAR(64) NOT NULL DEFAULT '',
  PRIMARY KEY (mrp_run_id),
  KEY idx_mrp_runs_status (status), KEY idx_mrp_runs_ref (ref_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='MRP运行';

CREATE TABLE IF NOT EXISTS erp_mrp_results (
  mrp_result_id                    VARCHAR(64) NOT NULL COMMENT '主键',
  code                             VARCHAR(64) NOT NULL DEFAULT '' COMMENT '编码',
  name                             VARCHAR(128) NOT NULL DEFAULT '' COMMENT '名称',
  status                           VARCHAR(32) NOT NULL DEFAULT '正常' COMMENT '状态',
  qty                              BIGINT NOT NULL DEFAULT 0 COMMENT '数量/值',
  amount                           BIGINT NOT NULL DEFAULT 0 COMMENT '金额(分)',
  ref_id                           VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联ID',
  ref_type                         VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联类型',
  plan_date                        VARCHAR(32) NOT NULL DEFAULT '' COMMENT '计划日期',
  owner                            VARCHAR(64) NOT NULL DEFAULT '' COMMENT '负责人',
  round_no                         INT NOT NULL DEFAULT 0 COMMENT '优化轮次',
  extra                            JSON NULL COMMENT '扩展字段',
  created_at                       DATETIME(3) NULL,
  updated_at                       DATETIME(3) NULL,
  created_by                       VARCHAR(64) NOT NULL DEFAULT '',
  updated_by                       VARCHAR(64) NOT NULL DEFAULT '',
  PRIMARY KEY (mrp_result_id),
  KEY idx_mrp_results_status (status), KEY idx_mrp_results_ref (ref_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='MRP净需求结果';

CREATE TABLE IF NOT EXISTS erp_demand_forecasts (
  demand_forecast_id               VARCHAR(64) NOT NULL COMMENT '主键',
  code                             VARCHAR(64) NOT NULL DEFAULT '' COMMENT '编码',
  name                             VARCHAR(128) NOT NULL DEFAULT '' COMMENT '名称',
  status                           VARCHAR(32) NOT NULL DEFAULT '正常' COMMENT '状态',
  qty                              BIGINT NOT NULL DEFAULT 0 COMMENT '数量/值',
  amount                           BIGINT NOT NULL DEFAULT 0 COMMENT '金额(分)',
  ref_id                           VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联ID',
  ref_type                         VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联类型',
  plan_date                        VARCHAR(32) NOT NULL DEFAULT '' COMMENT '计划日期',
  owner                            VARCHAR(64) NOT NULL DEFAULT '' COMMENT '负责人',
  round_no                         INT NOT NULL DEFAULT 0 COMMENT '优化轮次',
  extra                            JSON NULL COMMENT '扩展字段',
  created_at                       DATETIME(3) NULL,
  updated_at                       DATETIME(3) NULL,
  created_by                       VARCHAR(64) NOT NULL DEFAULT '',
  updated_by                       VARCHAR(64) NOT NULL DEFAULT '',
  PRIMARY KEY (demand_forecast_id),
  KEY idx_demand_forecasts_status (status), KEY idx_demand_forecasts_ref (ref_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='需求预测';

CREATE TABLE IF NOT EXISTS erp_planning_strategies (
  planning_strategie_id            VARCHAR(64) NOT NULL COMMENT '主键',
  code                             VARCHAR(64) NOT NULL DEFAULT '' COMMENT '编码',
  name                             VARCHAR(128) NOT NULL DEFAULT '' COMMENT '名称',
  status                           VARCHAR(32) NOT NULL DEFAULT '正常' COMMENT '状态',
  qty                              BIGINT NOT NULL DEFAULT 0 COMMENT '数量/值',
  amount                           BIGINT NOT NULL DEFAULT 0 COMMENT '金额(分)',
  ref_id                           VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联ID',
  ref_type                         VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联类型',
  plan_date                        VARCHAR(32) NOT NULL DEFAULT '' COMMENT '计划日期',
  owner                            VARCHAR(64) NOT NULL DEFAULT '' COMMENT '负责人',
  round_no                         INT NOT NULL DEFAULT 0 COMMENT '优化轮次',
  extra                            JSON NULL COMMENT '扩展字段',
  created_at                       DATETIME(3) NULL,
  updated_at                       DATETIME(3) NULL,
  created_by                       VARCHAR(64) NOT NULL DEFAULT '',
  updated_by                       VARCHAR(64) NOT NULL DEFAULT '',
  PRIMARY KEY (planning_strategie_id),
  KEY idx_planning_strategies_status (status), KEY idx_planning_strategies_ref (ref_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='计划策略';

CREATE TABLE IF NOT EXISTS erp_capacity_reservations (
  capacity_reservation_id          VARCHAR(64) NOT NULL COMMENT '主键',
  code                             VARCHAR(64) NOT NULL DEFAULT '' COMMENT '编码',
  name                             VARCHAR(128) NOT NULL DEFAULT '' COMMENT '名称',
  status                           VARCHAR(32) NOT NULL DEFAULT '正常' COMMENT '状态',
  qty                              BIGINT NOT NULL DEFAULT 0 COMMENT '数量/值',
  amount                           BIGINT NOT NULL DEFAULT 0 COMMENT '金额(分)',
  ref_id                           VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联ID',
  ref_type                         VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联类型',
  plan_date                        VARCHAR(32) NOT NULL DEFAULT '' COMMENT '计划日期',
  owner                            VARCHAR(64) NOT NULL DEFAULT '' COMMENT '负责人',
  round_no                         INT NOT NULL DEFAULT 0 COMMENT '优化轮次',
  extra                            JSON NULL COMMENT '扩展字段',
  created_at                       DATETIME(3) NULL,
  updated_at                       DATETIME(3) NULL,
  created_by                       VARCHAR(64) NOT NULL DEFAULT '',
  updated_by                       VARCHAR(64) NOT NULL DEFAULT '',
  PRIMARY KEY (capacity_reservation_id),
  KEY idx_capacity_reservations_status (status), KEY idx_capacity_reservations_ref (ref_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='产能占用';

CREATE TABLE IF NOT EXISTS erp_kit_check_results (
  kit_check_result_id              VARCHAR(64) NOT NULL COMMENT '主键',
  code                             VARCHAR(64) NOT NULL DEFAULT '' COMMENT '编码',
  name                             VARCHAR(128) NOT NULL DEFAULT '' COMMENT '名称',
  status                           VARCHAR(32) NOT NULL DEFAULT '正常' COMMENT '状态',
  qty                              BIGINT NOT NULL DEFAULT 0 COMMENT '数量/值',
  amount                           BIGINT NOT NULL DEFAULT 0 COMMENT '金额(分)',
  ref_id                           VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联ID',
  ref_type                         VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联类型',
  plan_date                        VARCHAR(32) NOT NULL DEFAULT '' COMMENT '计划日期',
  owner                            VARCHAR(64) NOT NULL DEFAULT '' COMMENT '负责人',
  round_no                         INT NOT NULL DEFAULT 0 COMMENT '优化轮次',
  extra                            JSON NULL COMMENT '扩展字段',
  created_at                       DATETIME(3) NULL,
  updated_at                       DATETIME(3) NULL,
  created_by                       VARCHAR(64) NOT NULL DEFAULT '',
  updated_by                       VARCHAR(64) NOT NULL DEFAULT '',
  PRIMARY KEY (kit_check_result_id),
  KEY idx_kit_check_results_status (status), KEY idx_kit_check_results_ref (ref_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='齐套检查结果';

CREATE TABLE IF NOT EXISTS erp_work_order_status_transitions (
  work_order_status_transition_id  VARCHAR(64) NOT NULL COMMENT '主键',
  code                             VARCHAR(64) NOT NULL DEFAULT '' COMMENT '编码',
  name                             VARCHAR(128) NOT NULL DEFAULT '' COMMENT '名称',
  status                           VARCHAR(32) NOT NULL DEFAULT '正常' COMMENT '状态',
  qty                              BIGINT NOT NULL DEFAULT 0 COMMENT '数量/值',
  amount                           BIGINT NOT NULL DEFAULT 0 COMMENT '金额(分)',
  ref_id                           VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联ID',
  ref_type                         VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联类型',
  plan_date                        VARCHAR(32) NOT NULL DEFAULT '' COMMENT '计划日期',
  owner                            VARCHAR(64) NOT NULL DEFAULT '' COMMENT '负责人',
  round_no                         INT NOT NULL DEFAULT 0 COMMENT '优化轮次',
  extra                            JSON NULL COMMENT '扩展字段',
  created_at                       DATETIME(3) NULL,
  updated_at                       DATETIME(3) NULL,
  created_by                       VARCHAR(64) NOT NULL DEFAULT '',
  updated_by                       VARCHAR(64) NOT NULL DEFAULT '',
  PRIMARY KEY (work_order_status_transition_id),
  KEY idx_work_order_status_transitions_status (status), KEY idx_work_order_status_transitions_ref (ref_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='工单状态流转';

CREATE TABLE IF NOT EXISTS erp_operation_dispatches (
  operation_dispatche_id           VARCHAR(64) NOT NULL COMMENT '主键',
  code                             VARCHAR(64) NOT NULL DEFAULT '' COMMENT '编码',
  name                             VARCHAR(128) NOT NULL DEFAULT '' COMMENT '名称',
  status                           VARCHAR(32) NOT NULL DEFAULT '正常' COMMENT '状态',
  qty                              BIGINT NOT NULL DEFAULT 0 COMMENT '数量/值',
  amount                           BIGINT NOT NULL DEFAULT 0 COMMENT '金额(分)',
  ref_id                           VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联ID',
  ref_type                         VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联类型',
  plan_date                        VARCHAR(32) NOT NULL DEFAULT '' COMMENT '计划日期',
  owner                            VARCHAR(64) NOT NULL DEFAULT '' COMMENT '负责人',
  round_no                         INT NOT NULL DEFAULT 0 COMMENT '优化轮次',
  extra                            JSON NULL COMMENT '扩展字段',
  created_at                       DATETIME(3) NULL,
  updated_at                       DATETIME(3) NULL,
  created_by                       VARCHAR(64) NOT NULL DEFAULT '',
  updated_by                       VARCHAR(64) NOT NULL DEFAULT '',
  PRIMARY KEY (operation_dispatche_id),
  KEY idx_operation_dispatches_status (status), KEY idx_operation_dispatches_ref (ref_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='工序派工';

CREATE TABLE IF NOT EXISTS erp_operation_time_tickets (
  operation_time_ticket_id         VARCHAR(64) NOT NULL COMMENT '主键',
  code                             VARCHAR(64) NOT NULL DEFAULT '' COMMENT '编码',
  name                             VARCHAR(128) NOT NULL DEFAULT '' COMMENT '名称',
  status                           VARCHAR(32) NOT NULL DEFAULT '正常' COMMENT '状态',
  qty                              BIGINT NOT NULL DEFAULT 0 COMMENT '数量/值',
  amount                           BIGINT NOT NULL DEFAULT 0 COMMENT '金额(分)',
  ref_id                           VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联ID',
  ref_type                         VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联类型',
  plan_date                        VARCHAR(32) NOT NULL DEFAULT '' COMMENT '计划日期',
  owner                            VARCHAR(64) NOT NULL DEFAULT '' COMMENT '负责人',
  round_no                         INT NOT NULL DEFAULT 0 COMMENT '优化轮次',
  extra                            JSON NULL COMMENT '扩展字段',
  created_at                       DATETIME(3) NULL,
  updated_at                       DATETIME(3) NULL,
  created_by                       VARCHAR(64) NOT NULL DEFAULT '',
  updated_by                       VARCHAR(64) NOT NULL DEFAULT '',
  PRIMARY KEY (operation_time_ticket_id),
  KEY idx_operation_time_tickets_status (status), KEY idx_operation_time_tickets_ref (ref_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='工序报工';

CREATE TABLE IF NOT EXISTS erp_work_order_issues (
  work_order_issue_id              VARCHAR(64) NOT NULL COMMENT '主键',
  code                             VARCHAR(64) NOT NULL DEFAULT '' COMMENT '编码',
  name                             VARCHAR(128) NOT NULL DEFAULT '' COMMENT '名称',
  status                           VARCHAR(32) NOT NULL DEFAULT '正常' COMMENT '状态',
  qty                              BIGINT NOT NULL DEFAULT 0 COMMENT '数量/值',
  amount                           BIGINT NOT NULL DEFAULT 0 COMMENT '金额(分)',
  ref_id                           VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联ID',
  ref_type                         VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联类型',
  plan_date                        VARCHAR(32) NOT NULL DEFAULT '' COMMENT '计划日期',
  owner                            VARCHAR(64) NOT NULL DEFAULT '' COMMENT '负责人',
  round_no                         INT NOT NULL DEFAULT 0 COMMENT '优化轮次',
  extra                            JSON NULL COMMENT '扩展字段',
  created_at                       DATETIME(3) NULL,
  updated_at                       DATETIME(3) NULL,
  created_by                       VARCHAR(64) NOT NULL DEFAULT '',
  updated_by                       VARCHAR(64) NOT NULL DEFAULT '',
  PRIMARY KEY (work_order_issue_id),
  KEY idx_work_order_issues_status (status), KEY idx_work_order_issues_ref (ref_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='工单领料';

CREATE TABLE IF NOT EXISTS erp_work_order_returns (
  work_order_return_id             VARCHAR(64) NOT NULL COMMENT '主键',
  code                             VARCHAR(64) NOT NULL DEFAULT '' COMMENT '编码',
  name                             VARCHAR(128) NOT NULL DEFAULT '' COMMENT '名称',
  status                           VARCHAR(32) NOT NULL DEFAULT '正常' COMMENT '状态',
  qty                              BIGINT NOT NULL DEFAULT 0 COMMENT '数量/值',
  amount                           BIGINT NOT NULL DEFAULT 0 COMMENT '金额(分)',
  ref_id                           VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联ID',
  ref_type                         VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联类型',
  plan_date                        VARCHAR(32) NOT NULL DEFAULT '' COMMENT '计划日期',
  owner                            VARCHAR(64) NOT NULL DEFAULT '' COMMENT '负责人',
  round_no                         INT NOT NULL DEFAULT 0 COMMENT '优化轮次',
  extra                            JSON NULL COMMENT '扩展字段',
  created_at                       DATETIME(3) NULL,
  updated_at                       DATETIME(3) NULL,
  created_by                       VARCHAR(64) NOT NULL DEFAULT '',
  updated_by                       VARCHAR(64) NOT NULL DEFAULT '',
  PRIMARY KEY (work_order_return_id),
  KEY idx_work_order_returns_status (status), KEY idx_work_order_returns_ref (ref_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='工单退料';

CREATE TABLE IF NOT EXISTS erp_wip_balances (
  wip_balance_id                   VARCHAR(64) NOT NULL COMMENT '主键',
  code                             VARCHAR(64) NOT NULL DEFAULT '' COMMENT '编码',
  name                             VARCHAR(128) NOT NULL DEFAULT '' COMMENT '名称',
  status                           VARCHAR(32) NOT NULL DEFAULT '正常' COMMENT '状态',
  qty                              BIGINT NOT NULL DEFAULT 0 COMMENT '数量/值',
  amount                           BIGINT NOT NULL DEFAULT 0 COMMENT '金额(分)',
  ref_id                           VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联ID',
  ref_type                         VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联类型',
  plan_date                        VARCHAR(32) NOT NULL DEFAULT '' COMMENT '计划日期',
  owner                            VARCHAR(64) NOT NULL DEFAULT '' COMMENT '负责人',
  round_no                         INT NOT NULL DEFAULT 0 COMMENT '优化轮次',
  extra                            JSON NULL COMMENT '扩展字段',
  created_at                       DATETIME(3) NULL,
  updated_at                       DATETIME(3) NULL,
  created_by                       VARCHAR(64) NOT NULL DEFAULT '',
  updated_by                       VARCHAR(64) NOT NULL DEFAULT '',
  PRIMARY KEY (wip_balance_id),
  KEY idx_wip_balances_status (status), KEY idx_wip_balances_ref (ref_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='在制品余额';

CREATE TABLE IF NOT EXISTS erp_batch_genealogies (
  batch_genealogie_id              VARCHAR(64) NOT NULL COMMENT '主键',
  code                             VARCHAR(64) NOT NULL DEFAULT '' COMMENT '编码',
  name                             VARCHAR(128) NOT NULL DEFAULT '' COMMENT '名称',
  status                           VARCHAR(32) NOT NULL DEFAULT '正常' COMMENT '状态',
  qty                              BIGINT NOT NULL DEFAULT 0 COMMENT '数量/值',
  amount                           BIGINT NOT NULL DEFAULT 0 COMMENT '金额(分)',
  ref_id                           VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联ID',
  ref_type                         VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联类型',
  plan_date                        VARCHAR(32) NOT NULL DEFAULT '' COMMENT '计划日期',
  owner                            VARCHAR(64) NOT NULL DEFAULT '' COMMENT '负责人',
  round_no                         INT NOT NULL DEFAULT 0 COMMENT '优化轮次',
  extra                            JSON NULL COMMENT '扩展字段',
  created_at                       DATETIME(3) NULL,
  updated_at                       DATETIME(3) NULL,
  created_by                       VARCHAR(64) NOT NULL DEFAULT '',
  updated_by                       VARCHAR(64) NOT NULL DEFAULT '',
  PRIMARY KEY (batch_genealogie_id),
  KEY idx_batch_genealogies_status (status), KEY idx_batch_genealogies_ref (ref_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='批次谱系';

CREATE TABLE IF NOT EXISTS erp_inspection_gates (
  inspection_gate_id               VARCHAR(64) NOT NULL COMMENT '主键',
  code                             VARCHAR(64) NOT NULL DEFAULT '' COMMENT '编码',
  name                             VARCHAR(128) NOT NULL DEFAULT '' COMMENT '名称',
  status                           VARCHAR(32) NOT NULL DEFAULT '正常' COMMENT '状态',
  qty                              BIGINT NOT NULL DEFAULT 0 COMMENT '数量/值',
  amount                           BIGINT NOT NULL DEFAULT 0 COMMENT '金额(分)',
  ref_id                           VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联ID',
  ref_type                         VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联类型',
  plan_date                        VARCHAR(32) NOT NULL DEFAULT '' COMMENT '计划日期',
  owner                            VARCHAR(64) NOT NULL DEFAULT '' COMMENT '负责人',
  round_no                         INT NOT NULL DEFAULT 0 COMMENT '优化轮次',
  extra                            JSON NULL COMMENT '扩展字段',
  created_at                       DATETIME(3) NULL,
  updated_at                       DATETIME(3) NULL,
  created_by                       VARCHAR(64) NOT NULL DEFAULT '',
  updated_by                       VARCHAR(64) NOT NULL DEFAULT '',
  PRIMARY KEY (inspection_gate_id),
  KEY idx_inspection_gates_status (status), KEY idx_inspection_gates_ref (ref_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='检验放行钩子';

CREATE TABLE IF NOT EXISTS erp_rework_orders (
  rework_order_id                  VARCHAR(64) NOT NULL COMMENT '主键',
  code                             VARCHAR(64) NOT NULL DEFAULT '' COMMENT '编码',
  name                             VARCHAR(128) NOT NULL DEFAULT '' COMMENT '名称',
  status                           VARCHAR(32) NOT NULL DEFAULT '正常' COMMENT '状态',
  qty                              BIGINT NOT NULL DEFAULT 0 COMMENT '数量/值',
  amount                           BIGINT NOT NULL DEFAULT 0 COMMENT '金额(分)',
  ref_id                           VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联ID',
  ref_type                         VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联类型',
  plan_date                        VARCHAR(32) NOT NULL DEFAULT '' COMMENT '计划日期',
  owner                            VARCHAR(64) NOT NULL DEFAULT '' COMMENT '负责人',
  round_no                         INT NOT NULL DEFAULT 0 COMMENT '优化轮次',
  extra                            JSON NULL COMMENT '扩展字段',
  created_at                       DATETIME(3) NULL,
  updated_at                       DATETIME(3) NULL,
  created_by                       VARCHAR(64) NOT NULL DEFAULT '',
  updated_by                       VARCHAR(64) NOT NULL DEFAULT '',
  PRIMARY KEY (rework_order_id),
  KEY idx_rework_orders_status (status), KEY idx_rework_orders_ref (ref_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='返工单';

CREATE TABLE IF NOT EXISTS erp_equipment (
  equipment_id                     VARCHAR(64) NOT NULL COMMENT '主键',
  code                             VARCHAR(64) NOT NULL DEFAULT '' COMMENT '编码',
  name                             VARCHAR(128) NOT NULL DEFAULT '' COMMENT '名称',
  status                           VARCHAR(32) NOT NULL DEFAULT '正常' COMMENT '状态',
  qty                              BIGINT NOT NULL DEFAULT 0 COMMENT '数量/值',
  amount                           BIGINT NOT NULL DEFAULT 0 COMMENT '金额(分)',
  ref_id                           VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联ID',
  ref_type                         VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联类型',
  plan_date                        VARCHAR(32) NOT NULL DEFAULT '' COMMENT '计划日期',
  owner                            VARCHAR(64) NOT NULL DEFAULT '' COMMENT '负责人',
  round_no                         INT NOT NULL DEFAULT 0 COMMENT '优化轮次',
  extra                            JSON NULL COMMENT '扩展字段',
  created_at                       DATETIME(3) NULL,
  updated_at                       DATETIME(3) NULL,
  created_by                       VARCHAR(64) NOT NULL DEFAULT '',
  updated_by                       VARCHAR(64) NOT NULL DEFAULT '',
  PRIMARY KEY (equipment_id),
  KEY idx_equipment_status (status), KEY idx_equipment_ref (ref_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='设备台账';

CREATE TABLE IF NOT EXISTS erp_maintenance_plans (
  maintenance_plan_id              VARCHAR(64) NOT NULL COMMENT '主键',
  code                             VARCHAR(64) NOT NULL DEFAULT '' COMMENT '编码',
  name                             VARCHAR(128) NOT NULL DEFAULT '' COMMENT '名称',
  status                           VARCHAR(32) NOT NULL DEFAULT '正常' COMMENT '状态',
  qty                              BIGINT NOT NULL DEFAULT 0 COMMENT '数量/值',
  amount                           BIGINT NOT NULL DEFAULT 0 COMMENT '金额(分)',
  ref_id                           VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联ID',
  ref_type                         VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联类型',
  plan_date                        VARCHAR(32) NOT NULL DEFAULT '' COMMENT '计划日期',
  owner                            VARCHAR(64) NOT NULL DEFAULT '' COMMENT '负责人',
  round_no                         INT NOT NULL DEFAULT 0 COMMENT '优化轮次',
  extra                            JSON NULL COMMENT '扩展字段',
  created_at                       DATETIME(3) NULL,
  updated_at                       DATETIME(3) NULL,
  created_by                       VARCHAR(64) NOT NULL DEFAULT '',
  updated_by                       VARCHAR(64) NOT NULL DEFAULT '',
  PRIMARY KEY (maintenance_plan_id),
  KEY idx_maintenance_plans_status (status), KEY idx_maintenance_plans_ref (ref_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='保养计划';

CREATE TABLE IF NOT EXISTS erp_maintenance_orders (
  maintenance_order_id             VARCHAR(64) NOT NULL COMMENT '主键',
  code                             VARCHAR(64) NOT NULL DEFAULT '' COMMENT '编码',
  name                             VARCHAR(128) NOT NULL DEFAULT '' COMMENT '名称',
  status                           VARCHAR(32) NOT NULL DEFAULT '正常' COMMENT '状态',
  qty                              BIGINT NOT NULL DEFAULT 0 COMMENT '数量/值',
  amount                           BIGINT NOT NULL DEFAULT 0 COMMENT '金额(分)',
  ref_id                           VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联ID',
  ref_type                         VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联类型',
  plan_date                        VARCHAR(32) NOT NULL DEFAULT '' COMMENT '计划日期',
  owner                            VARCHAR(64) NOT NULL DEFAULT '' COMMENT '负责人',
  round_no                         INT NOT NULL DEFAULT 0 COMMENT '优化轮次',
  extra                            JSON NULL COMMENT '扩展字段',
  created_at                       DATETIME(3) NULL,
  updated_at                       DATETIME(3) NULL,
  created_by                       VARCHAR(64) NOT NULL DEFAULT '',
  updated_by                       VARCHAR(64) NOT NULL DEFAULT '',
  PRIMARY KEY (maintenance_order_id),
  KEY idx_maintenance_orders_status (status), KEY idx_maintenance_orders_ref (ref_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='保养工单';

CREATE TABLE IF NOT EXISTS erp_oee_records (
  oee_record_id                    VARCHAR(64) NOT NULL COMMENT '主键',
  code                             VARCHAR(64) NOT NULL DEFAULT '' COMMENT '编码',
  name                             VARCHAR(128) NOT NULL DEFAULT '' COMMENT '名称',
  status                           VARCHAR(32) NOT NULL DEFAULT '正常' COMMENT '状态',
  qty                              BIGINT NOT NULL DEFAULT 0 COMMENT '数量/值',
  amount                           BIGINT NOT NULL DEFAULT 0 COMMENT '金额(分)',
  ref_id                           VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联ID',
  ref_type                         VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联类型',
  plan_date                        VARCHAR(32) NOT NULL DEFAULT '' COMMENT '计划日期',
  owner                            VARCHAR(64) NOT NULL DEFAULT '' COMMENT '负责人',
  round_no                         INT NOT NULL DEFAULT 0 COMMENT '优化轮次',
  extra                            JSON NULL COMMENT '扩展字段',
  created_at                       DATETIME(3) NULL,
  updated_at                       DATETIME(3) NULL,
  created_by                       VARCHAR(64) NOT NULL DEFAULT '',
  updated_by                       VARCHAR(64) NOT NULL DEFAULT '',
  PRIMARY KEY (oee_record_id),
  KEY idx_oee_records_status (status), KEY idx_oee_records_ref (ref_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='OEE记录';

CREATE TABLE IF NOT EXISTS erp_oee_loss_reasons (
  oee_loss_reason_id               VARCHAR(64) NOT NULL COMMENT '主键',
  code                             VARCHAR(64) NOT NULL DEFAULT '' COMMENT '编码',
  name                             VARCHAR(128) NOT NULL DEFAULT '' COMMENT '名称',
  status                           VARCHAR(32) NOT NULL DEFAULT '正常' COMMENT '状态',
  qty                              BIGINT NOT NULL DEFAULT 0 COMMENT '数量/值',
  amount                           BIGINT NOT NULL DEFAULT 0 COMMENT '金额(分)',
  ref_id                           VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联ID',
  ref_type                         VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联类型',
  plan_date                        VARCHAR(32) NOT NULL DEFAULT '' COMMENT '计划日期',
  owner                            VARCHAR(64) NOT NULL DEFAULT '' COMMENT '负责人',
  round_no                         INT NOT NULL DEFAULT 0 COMMENT '优化轮次',
  extra                            JSON NULL COMMENT '扩展字段',
  created_at                       DATETIME(3) NULL,
  updated_at                       DATETIME(3) NULL,
  created_by                       VARCHAR(64) NOT NULL DEFAULT '',
  updated_by                       VARCHAR(64) NOT NULL DEFAULT '',
  PRIMARY KEY (oee_loss_reason_id),
  KEY idx_oee_loss_reasons_status (status), KEY idx_oee_loss_reasons_ref (ref_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='OEE损失原因';

CREATE TABLE IF NOT EXISTS erp_putaway_rules (
  putaway_rule_id                  VARCHAR(64) NOT NULL COMMENT '主键',
  code                             VARCHAR(64) NOT NULL DEFAULT '' COMMENT '编码',
  name                             VARCHAR(128) NOT NULL DEFAULT '' COMMENT '名称',
  status                           VARCHAR(32) NOT NULL DEFAULT '正常' COMMENT '状态',
  qty                              BIGINT NOT NULL DEFAULT 0 COMMENT '数量/值',
  amount                           BIGINT NOT NULL DEFAULT 0 COMMENT '金额(分)',
  ref_id                           VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联ID',
  ref_type                         VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联类型',
  plan_date                        VARCHAR(32) NOT NULL DEFAULT '' COMMENT '计划日期',
  owner                            VARCHAR(64) NOT NULL DEFAULT '' COMMENT '负责人',
  round_no                         INT NOT NULL DEFAULT 0 COMMENT '优化轮次',
  extra                            JSON NULL COMMENT '扩展字段',
  created_at                       DATETIME(3) NULL,
  updated_at                       DATETIME(3) NULL,
  created_by                       VARCHAR(64) NOT NULL DEFAULT '',
  updated_by                       VARCHAR(64) NOT NULL DEFAULT '',
  PRIMARY KEY (putaway_rule_id),
  KEY idx_putaway_rules_status (status), KEY idx_putaway_rules_ref (ref_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='上架规则';

CREATE TABLE IF NOT EXISTS erp_pick_waves (
  pick_wave_id                     VARCHAR(64) NOT NULL COMMENT '主键',
  code                             VARCHAR(64) NOT NULL DEFAULT '' COMMENT '编码',
  name                             VARCHAR(128) NOT NULL DEFAULT '' COMMENT '名称',
  status                           VARCHAR(32) NOT NULL DEFAULT '正常' COMMENT '状态',
  qty                              BIGINT NOT NULL DEFAULT 0 COMMENT '数量/值',
  amount                           BIGINT NOT NULL DEFAULT 0 COMMENT '金额(分)',
  ref_id                           VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联ID',
  ref_type                         VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联类型',
  plan_date                        VARCHAR(32) NOT NULL DEFAULT '' COMMENT '计划日期',
  owner                            VARCHAR(64) NOT NULL DEFAULT '' COMMENT '负责人',
  round_no                         INT NOT NULL DEFAULT 0 COMMENT '优化轮次',
  extra                            JSON NULL COMMENT '扩展字段',
  created_at                       DATETIME(3) NULL,
  updated_at                       DATETIME(3) NULL,
  created_by                       VARCHAR(64) NOT NULL DEFAULT '',
  updated_by                       VARCHAR(64) NOT NULL DEFAULT '',
  PRIMARY KEY (pick_wave_id),
  KEY idx_pick_waves_status (status), KEY idx_pick_waves_ref (ref_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='拣货波次';

CREATE TABLE IF NOT EXISTS erp_pick_tasks (
  pick_task_id                     VARCHAR(64) NOT NULL COMMENT '主键',
  code                             VARCHAR(64) NOT NULL DEFAULT '' COMMENT '编码',
  name                             VARCHAR(128) NOT NULL DEFAULT '' COMMENT '名称',
  status                           VARCHAR(32) NOT NULL DEFAULT '正常' COMMENT '状态',
  qty                              BIGINT NOT NULL DEFAULT 0 COMMENT '数量/值',
  amount                           BIGINT NOT NULL DEFAULT 0 COMMENT '金额(分)',
  ref_id                           VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联ID',
  ref_type                         VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联类型',
  plan_date                        VARCHAR(32) NOT NULL DEFAULT '' COMMENT '计划日期',
  owner                            VARCHAR(64) NOT NULL DEFAULT '' COMMENT '负责人',
  round_no                         INT NOT NULL DEFAULT 0 COMMENT '优化轮次',
  extra                            JSON NULL COMMENT '扩展字段',
  created_at                       DATETIME(3) NULL,
  updated_at                       DATETIME(3) NULL,
  created_by                       VARCHAR(64) NOT NULL DEFAULT '',
  updated_by                       VARCHAR(64) NOT NULL DEFAULT '',
  PRIMARY KEY (pick_task_id),
  KEY idx_pick_tasks_status (status), KEY idx_pick_tasks_ref (ref_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='拣货任务';

CREATE TABLE IF NOT EXISTS erp_replenishment_tasks (
  replenishment_task_id            VARCHAR(64) NOT NULL COMMENT '主键',
  code                             VARCHAR(64) NOT NULL DEFAULT '' COMMENT '编码',
  name                             VARCHAR(128) NOT NULL DEFAULT '' COMMENT '名称',
  status                           VARCHAR(32) NOT NULL DEFAULT '正常' COMMENT '状态',
  qty                              BIGINT NOT NULL DEFAULT 0 COMMENT '数量/值',
  amount                           BIGINT NOT NULL DEFAULT 0 COMMENT '金额(分)',
  ref_id                           VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联ID',
  ref_type                         VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联类型',
  plan_date                        VARCHAR(32) NOT NULL DEFAULT '' COMMENT '计划日期',
  owner                            VARCHAR(64) NOT NULL DEFAULT '' COMMENT '负责人',
  round_no                         INT NOT NULL DEFAULT 0 COMMENT '优化轮次',
  extra                            JSON NULL COMMENT '扩展字段',
  created_at                       DATETIME(3) NULL,
  updated_at                       DATETIME(3) NULL,
  created_by                       VARCHAR(64) NOT NULL DEFAULT '',
  updated_by                       VARCHAR(64) NOT NULL DEFAULT '',
  PRIMARY KEY (replenishment_task_id),
  KEY idx_replenishment_tasks_status (status), KEY idx_replenishment_tasks_ref (ref_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='补货任务';

CREATE TABLE IF NOT EXISTS erp_stock_status_changes (
  stock_status_change_id           VARCHAR(64) NOT NULL COMMENT '主键',
  code                             VARCHAR(64) NOT NULL DEFAULT '' COMMENT '编码',
  name                             VARCHAR(128) NOT NULL DEFAULT '' COMMENT '名称',
  status                           VARCHAR(32) NOT NULL DEFAULT '正常' COMMENT '状态',
  qty                              BIGINT NOT NULL DEFAULT 0 COMMENT '数量/值',
  amount                           BIGINT NOT NULL DEFAULT 0 COMMENT '金额(分)',
  ref_id                           VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联ID',
  ref_type                         VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联类型',
  plan_date                        VARCHAR(32) NOT NULL DEFAULT '' COMMENT '计划日期',
  owner                            VARCHAR(64) NOT NULL DEFAULT '' COMMENT '负责人',
  round_no                         INT NOT NULL DEFAULT 0 COMMENT '优化轮次',
  extra                            JSON NULL COMMENT '扩展字段',
  created_at                       DATETIME(3) NULL,
  updated_at                       DATETIME(3) NULL,
  created_by                       VARCHAR(64) NOT NULL DEFAULT '',
  updated_by                       VARCHAR(64) NOT NULL DEFAULT '',
  PRIMARY KEY (stock_status_change_id),
  KEY idx_stock_status_changes_status (status), KEY idx_stock_status_changes_ref (ref_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='库存状态变更';

CREATE TABLE IF NOT EXISTS erp_cycle_count_plans (
  cycle_count_plan_id              VARCHAR(64) NOT NULL COMMENT '主键',
  code                             VARCHAR(64) NOT NULL DEFAULT '' COMMENT '编码',
  name                             VARCHAR(128) NOT NULL DEFAULT '' COMMENT '名称',
  status                           VARCHAR(32) NOT NULL DEFAULT '正常' COMMENT '状态',
  qty                              BIGINT NOT NULL DEFAULT 0 COMMENT '数量/值',
  amount                           BIGINT NOT NULL DEFAULT 0 COMMENT '金额(分)',
  ref_id                           VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联ID',
  ref_type                         VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联类型',
  plan_date                        VARCHAR(32) NOT NULL DEFAULT '' COMMENT '计划日期',
  owner                            VARCHAR(64) NOT NULL DEFAULT '' COMMENT '负责人',
  round_no                         INT NOT NULL DEFAULT 0 COMMENT '优化轮次',
  extra                            JSON NULL COMMENT '扩展字段',
  created_at                       DATETIME(3) NULL,
  updated_at                       DATETIME(3) NULL,
  created_by                       VARCHAR(64) NOT NULL DEFAULT '',
  updated_by                       VARCHAR(64) NOT NULL DEFAULT '',
  PRIMARY KEY (cycle_count_plan_id),
  KEY idx_cycle_count_plans_status (status), KEY idx_cycle_count_plans_ref (ref_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='循环盘点计划';

CREATE TABLE IF NOT EXISTS erp_inventory_age_snapshots (
  inventory_age_snapshot_id        VARCHAR(64) NOT NULL COMMENT '主键',
  code                             VARCHAR(64) NOT NULL DEFAULT '' COMMENT '编码',
  name                             VARCHAR(128) NOT NULL DEFAULT '' COMMENT '名称',
  status                           VARCHAR(32) NOT NULL DEFAULT '正常' COMMENT '状态',
  qty                              BIGINT NOT NULL DEFAULT 0 COMMENT '数量/值',
  amount                           BIGINT NOT NULL DEFAULT 0 COMMENT '金额(分)',
  ref_id                           VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联ID',
  ref_type                         VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联类型',
  plan_date                        VARCHAR(32) NOT NULL DEFAULT '' COMMENT '计划日期',
  owner                            VARCHAR(64) NOT NULL DEFAULT '' COMMENT '负责人',
  round_no                         INT NOT NULL DEFAULT 0 COMMENT '优化轮次',
  extra                            JSON NULL COMMENT '扩展字段',
  created_at                       DATETIME(3) NULL,
  updated_at                       DATETIME(3) NULL,
  created_by                       VARCHAR(64) NOT NULL DEFAULT '',
  updated_by                       VARCHAR(64) NOT NULL DEFAULT '',
  PRIMARY KEY (inventory_age_snapshot_id),
  KEY idx_inventory_age_snapshots_status (status), KEY idx_inventory_age_snapshots_ref (ref_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='库龄快照';

CREATE TABLE IF NOT EXISTS erp_accounting_documents (
  accounting_document_id           VARCHAR(64) NOT NULL COMMENT '主键',
  code                             VARCHAR(64) NOT NULL DEFAULT '' COMMENT '编码',
  name                             VARCHAR(128) NOT NULL DEFAULT '' COMMENT '名称',
  status                           VARCHAR(32) NOT NULL DEFAULT '正常' COMMENT '状态',
  qty                              BIGINT NOT NULL DEFAULT 0 COMMENT '数量/值',
  amount                           BIGINT NOT NULL DEFAULT 0 COMMENT '金额(分)',
  ref_id                           VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联ID',
  ref_type                         VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联类型',
  plan_date                        VARCHAR(32) NOT NULL DEFAULT '' COMMENT '计划日期',
  owner                            VARCHAR(64) NOT NULL DEFAULT '' COMMENT '负责人',
  round_no                         INT NOT NULL DEFAULT 0 COMMENT '优化轮次',
  extra                            JSON NULL COMMENT '扩展字段',
  created_at                       DATETIME(3) NULL,
  updated_at                       DATETIME(3) NULL,
  created_by                       VARCHAR(64) NOT NULL DEFAULT '',
  updated_by                       VARCHAR(64) NOT NULL DEFAULT '',
  PRIMARY KEY (accounting_document_id),
  KEY idx_accounting_documents_status (status), KEY idx_accounting_documents_ref (ref_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='会计凭证';

CREATE TABLE IF NOT EXISTS erp_inventory_account_mappings (
  inventory_account_mapping_id     VARCHAR(64) NOT NULL COMMENT '主键',
  code                             VARCHAR(64) NOT NULL DEFAULT '' COMMENT '编码',
  name                             VARCHAR(128) NOT NULL DEFAULT '' COMMENT '名称',
  status                           VARCHAR(32) NOT NULL DEFAULT '正常' COMMENT '状态',
  qty                              BIGINT NOT NULL DEFAULT 0 COMMENT '数量/值',
  amount                           BIGINT NOT NULL DEFAULT 0 COMMENT '金额(分)',
  ref_id                           VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联ID',
  ref_type                         VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联类型',
  plan_date                        VARCHAR(32) NOT NULL DEFAULT '' COMMENT '计划日期',
  owner                            VARCHAR(64) NOT NULL DEFAULT '' COMMENT '负责人',
  round_no                         INT NOT NULL DEFAULT 0 COMMENT '优化轮次',
  extra                            JSON NULL COMMENT '扩展字段',
  created_at                       DATETIME(3) NULL,
  updated_at                       DATETIME(3) NULL,
  created_by                       VARCHAR(64) NOT NULL DEFAULT '',
  updated_by                       VARCHAR(64) NOT NULL DEFAULT '',
  PRIMARY KEY (inventory_account_mapping_id),
  KEY idx_inventory_account_mappings_status (status), KEY idx_inventory_account_mappings_ref (ref_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='库存科目映射';

CREATE TABLE IF NOT EXISTS erp_inspection_plans (
  inspection_plan_id               VARCHAR(64) NOT NULL COMMENT '主键',
  code                             VARCHAR(64) NOT NULL DEFAULT '' COMMENT '编码',
  name                             VARCHAR(128) NOT NULL DEFAULT '' COMMENT '名称',
  status                           VARCHAR(32) NOT NULL DEFAULT '正常' COMMENT '状态',
  qty                              BIGINT NOT NULL DEFAULT 0 COMMENT '数量/值',
  amount                           BIGINT NOT NULL DEFAULT 0 COMMENT '金额(分)',
  ref_id                           VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联ID',
  ref_type                         VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联类型',
  plan_date                        VARCHAR(32) NOT NULL DEFAULT '' COMMENT '计划日期',
  owner                            VARCHAR(64) NOT NULL DEFAULT '' COMMENT '负责人',
  round_no                         INT NOT NULL DEFAULT 0 COMMENT '优化轮次',
  extra                            JSON NULL COMMENT '扩展字段',
  created_at                       DATETIME(3) NULL,
  updated_at                       DATETIME(3) NULL,
  created_by                       VARCHAR(64) NOT NULL DEFAULT '',
  updated_by                       VARCHAR(64) NOT NULL DEFAULT '',
  PRIMARY KEY (inspection_plan_id),
  KEY idx_inspection_plans_status (status), KEY idx_inspection_plans_ref (ref_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='检验计划';

CREATE TABLE IF NOT EXISTS erp_inspection_characteristics (
  inspection_characteristic_id     VARCHAR(64) NOT NULL COMMENT '主键',
  code                             VARCHAR(64) NOT NULL DEFAULT '' COMMENT '编码',
  name                             VARCHAR(128) NOT NULL DEFAULT '' COMMENT '名称',
  status                           VARCHAR(32) NOT NULL DEFAULT '正常' COMMENT '状态',
  qty                              BIGINT NOT NULL DEFAULT 0 COMMENT '数量/值',
  amount                           BIGINT NOT NULL DEFAULT 0 COMMENT '金额(分)',
  ref_id                           VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联ID',
  ref_type                         VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联类型',
  plan_date                        VARCHAR(32) NOT NULL DEFAULT '' COMMENT '计划日期',
  owner                            VARCHAR(64) NOT NULL DEFAULT '' COMMENT '负责人',
  round_no                         INT NOT NULL DEFAULT 0 COMMENT '优化轮次',
  extra                            JSON NULL COMMENT '扩展字段',
  created_at                       DATETIME(3) NULL,
  updated_at                       DATETIME(3) NULL,
  created_by                       VARCHAR(64) NOT NULL DEFAULT '',
  updated_by                       VARCHAR(64) NOT NULL DEFAULT '',
  PRIMARY KEY (inspection_characteristic_id),
  KEY idx_inspection_characteristics_status (status), KEY idx_inspection_characteristics_ref (ref_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='检验特性';

CREATE TABLE IF NOT EXISTS erp_sampling_schemes (
  sampling_scheme_id               VARCHAR(64) NOT NULL COMMENT '主键',
  code                             VARCHAR(64) NOT NULL DEFAULT '' COMMENT '编码',
  name                             VARCHAR(128) NOT NULL DEFAULT '' COMMENT '名称',
  status                           VARCHAR(32) NOT NULL DEFAULT '正常' COMMENT '状态',
  qty                              BIGINT NOT NULL DEFAULT 0 COMMENT '数量/值',
  amount                           BIGINT NOT NULL DEFAULT 0 COMMENT '金额(分)',
  ref_id                           VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联ID',
  ref_type                         VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联类型',
  plan_date                        VARCHAR(32) NOT NULL DEFAULT '' COMMENT '计划日期',
  owner                            VARCHAR(64) NOT NULL DEFAULT '' COMMENT '负责人',
  round_no                         INT NOT NULL DEFAULT 0 COMMENT '优化轮次',
  extra                            JSON NULL COMMENT '扩展字段',
  created_at                       DATETIME(3) NULL,
  updated_at                       DATETIME(3) NULL,
  created_by                       VARCHAR(64) NOT NULL DEFAULT '',
  updated_by                       VARCHAR(64) NOT NULL DEFAULT '',
  PRIMARY KEY (sampling_scheme_id),
  KEY idx_sampling_schemes_status (status), KEY idx_sampling_schemes_ref (ref_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='抽样方案';

CREATE TABLE IF NOT EXISTS erp_inspection_lots (
  inspection_lot_id                VARCHAR(64) NOT NULL COMMENT '主键',
  code                             VARCHAR(64) NOT NULL DEFAULT '' COMMENT '编码',
  name                             VARCHAR(128) NOT NULL DEFAULT '' COMMENT '名称',
  status                           VARCHAR(32) NOT NULL DEFAULT '正常' COMMENT '状态',
  qty                              BIGINT NOT NULL DEFAULT 0 COMMENT '数量/值',
  amount                           BIGINT NOT NULL DEFAULT 0 COMMENT '金额(分)',
  ref_id                           VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联ID',
  ref_type                         VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联类型',
  plan_date                        VARCHAR(32) NOT NULL DEFAULT '' COMMENT '计划日期',
  owner                            VARCHAR(64) NOT NULL DEFAULT '' COMMENT '负责人',
  round_no                         INT NOT NULL DEFAULT 0 COMMENT '优化轮次',
  extra                            JSON NULL COMMENT '扩展字段',
  created_at                       DATETIME(3) NULL,
  updated_at                       DATETIME(3) NULL,
  created_by                       VARCHAR(64) NOT NULL DEFAULT '',
  updated_by                       VARCHAR(64) NOT NULL DEFAULT '',
  PRIMARY KEY (inspection_lot_id),
  KEY idx_inspection_lots_status (status), KEY idx_inspection_lots_ref (ref_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='检验批';

CREATE TABLE IF NOT EXISTS erp_inspection_results (
  inspection_result_id             VARCHAR(64) NOT NULL COMMENT '主键',
  code                             VARCHAR(64) NOT NULL DEFAULT '' COMMENT '编码',
  name                             VARCHAR(128) NOT NULL DEFAULT '' COMMENT '名称',
  status                           VARCHAR(32) NOT NULL DEFAULT '正常' COMMENT '状态',
  qty                              BIGINT NOT NULL DEFAULT 0 COMMENT '数量/值',
  amount                           BIGINT NOT NULL DEFAULT 0 COMMENT '金额(分)',
  ref_id                           VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联ID',
  ref_type                         VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联类型',
  plan_date                        VARCHAR(32) NOT NULL DEFAULT '' COMMENT '计划日期',
  owner                            VARCHAR(64) NOT NULL DEFAULT '' COMMENT '负责人',
  round_no                         INT NOT NULL DEFAULT 0 COMMENT '优化轮次',
  extra                            JSON NULL COMMENT '扩展字段',
  created_at                       DATETIME(3) NULL,
  updated_at                       DATETIME(3) NULL,
  created_by                       VARCHAR(64) NOT NULL DEFAULT '',
  updated_by                       VARCHAR(64) NOT NULL DEFAULT '',
  PRIMARY KEY (inspection_result_id),
  KEY idx_inspection_results_status (status), KEY idx_inspection_results_ref (ref_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='检验结果';

CREATE TABLE IF NOT EXISTS erp_oqc_releases (
  oqc_release_id                   VARCHAR(64) NOT NULL COMMENT '主键',
  code                             VARCHAR(64) NOT NULL DEFAULT '' COMMENT '编码',
  name                             VARCHAR(128) NOT NULL DEFAULT '' COMMENT '名称',
  status                           VARCHAR(32) NOT NULL DEFAULT '正常' COMMENT '状态',
  qty                              BIGINT NOT NULL DEFAULT 0 COMMENT '数量/值',
  amount                           BIGINT NOT NULL DEFAULT 0 COMMENT '金额(分)',
  ref_id                           VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联ID',
  ref_type                         VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联类型',
  plan_date                        VARCHAR(32) NOT NULL DEFAULT '' COMMENT '计划日期',
  owner                            VARCHAR(64) NOT NULL DEFAULT '' COMMENT '负责人',
  round_no                         INT NOT NULL DEFAULT 0 COMMENT '优化轮次',
  extra                            JSON NULL COMMENT '扩展字段',
  created_at                       DATETIME(3) NULL,
  updated_at                       DATETIME(3) NULL,
  created_by                       VARCHAR(64) NOT NULL DEFAULT '',
  updated_by                       VARCHAR(64) NOT NULL DEFAULT '',
  PRIMARY KEY (oqc_release_id),
  KEY idx_oqc_releases_status (status), KEY idx_oqc_releases_ref (ref_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='成品放行';

CREATE TABLE IF NOT EXISTS erp_ncr_reports (
  ncr_report_id                    VARCHAR(64) NOT NULL COMMENT '主键',
  code                             VARCHAR(64) NOT NULL DEFAULT '' COMMENT '编码',
  name                             VARCHAR(128) NOT NULL DEFAULT '' COMMENT '名称',
  status                           VARCHAR(32) NOT NULL DEFAULT '正常' COMMENT '状态',
  qty                              BIGINT NOT NULL DEFAULT 0 COMMENT '数量/值',
  amount                           BIGINT NOT NULL DEFAULT 0 COMMENT '金额(分)',
  ref_id                           VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联ID',
  ref_type                         VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联类型',
  plan_date                        VARCHAR(32) NOT NULL DEFAULT '' COMMENT '计划日期',
  owner                            VARCHAR(64) NOT NULL DEFAULT '' COMMENT '负责人',
  round_no                         INT NOT NULL DEFAULT 0 COMMENT '优化轮次',
  extra                            JSON NULL COMMENT '扩展字段',
  created_at                       DATETIME(3) NULL,
  updated_at                       DATETIME(3) NULL,
  created_by                       VARCHAR(64) NOT NULL DEFAULT '',
  updated_by                       VARCHAR(64) NOT NULL DEFAULT '',
  PRIMARY KEY (ncr_report_id),
  KEY idx_ncr_reports_status (status), KEY idx_ncr_reports_ref (ref_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='不合格品报告';

CREATE TABLE IF NOT EXISTS erp_capa_actions (
  capa_action_id                   VARCHAR(64) NOT NULL COMMENT '主键',
  code                             VARCHAR(64) NOT NULL DEFAULT '' COMMENT '编码',
  name                             VARCHAR(128) NOT NULL DEFAULT '' COMMENT '名称',
  status                           VARCHAR(32) NOT NULL DEFAULT '正常' COMMENT '状态',
  qty                              BIGINT NOT NULL DEFAULT 0 COMMENT '数量/值',
  amount                           BIGINT NOT NULL DEFAULT 0 COMMENT '金额(分)',
  ref_id                           VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联ID',
  ref_type                         VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联类型',
  plan_date                        VARCHAR(32) NOT NULL DEFAULT '' COMMENT '计划日期',
  owner                            VARCHAR(64) NOT NULL DEFAULT '' COMMENT '负责人',
  round_no                         INT NOT NULL DEFAULT 0 COMMENT '优化轮次',
  extra                            JSON NULL COMMENT '扩展字段',
  created_at                       DATETIME(3) NULL,
  updated_at                       DATETIME(3) NULL,
  created_by                       VARCHAR(64) NOT NULL DEFAULT '',
  updated_by                       VARCHAR(64) NOT NULL DEFAULT '',
  PRIMARY KEY (capa_action_id),
  KEY idx_capa_actions_status (status), KEY idx_capa_actions_ref (ref_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='CAPA措施';

CREATE TABLE IF NOT EXISTS erp_spc_control_charts (
  spc_control_chart_id             VARCHAR(64) NOT NULL COMMENT '主键',
  code                             VARCHAR(64) NOT NULL DEFAULT '' COMMENT '编码',
  name                             VARCHAR(128) NOT NULL DEFAULT '' COMMENT '名称',
  status                           VARCHAR(32) NOT NULL DEFAULT '正常' COMMENT '状态',
  qty                              BIGINT NOT NULL DEFAULT 0 COMMENT '数量/值',
  amount                           BIGINT NOT NULL DEFAULT 0 COMMENT '金额(分)',
  ref_id                           VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联ID',
  ref_type                         VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联类型',
  plan_date                        VARCHAR(32) NOT NULL DEFAULT '' COMMENT '计划日期',
  owner                            VARCHAR(64) NOT NULL DEFAULT '' COMMENT '负责人',
  round_no                         INT NOT NULL DEFAULT 0 COMMENT '优化轮次',
  extra                            JSON NULL COMMENT '扩展字段',
  created_at                       DATETIME(3) NULL,
  updated_at                       DATETIME(3) NULL,
  created_by                       VARCHAR(64) NOT NULL DEFAULT '',
  updated_by                       VARCHAR(64) NOT NULL DEFAULT '',
  PRIMARY KEY (spc_control_chart_id),
  KEY idx_spc_control_charts_status (status), KEY idx_spc_control_charts_ref (ref_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='SPC控制图';

CREATE TABLE IF NOT EXISTS erp_suppliers (
  supplier_id                      VARCHAR(64) NOT NULL COMMENT '主键',
  code                             VARCHAR(64) NOT NULL DEFAULT '' COMMENT '编码',
  name                             VARCHAR(128) NOT NULL DEFAULT '' COMMENT '名称',
  status                           VARCHAR(32) NOT NULL DEFAULT '正常' COMMENT '状态',
  qty                              BIGINT NOT NULL DEFAULT 0 COMMENT '数量/值',
  amount                           BIGINT NOT NULL DEFAULT 0 COMMENT '金额(分)',
  ref_id                           VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联ID',
  ref_type                         VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联类型',
  plan_date                        VARCHAR(32) NOT NULL DEFAULT '' COMMENT '计划日期',
  owner                            VARCHAR(64) NOT NULL DEFAULT '' COMMENT '负责人',
  round_no                         INT NOT NULL DEFAULT 0 COMMENT '优化轮次',
  extra                            JSON NULL COMMENT '扩展字段',
  created_at                       DATETIME(3) NULL,
  updated_at                       DATETIME(3) NULL,
  created_by                       VARCHAR(64) NOT NULL DEFAULT '',
  updated_by                       VARCHAR(64) NOT NULL DEFAULT '',
  PRIMARY KEY (supplier_id),
  KEY idx_suppliers_status (status), KEY idx_suppliers_ref (ref_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='供应商主数据';

CREATE TABLE IF NOT EXISTS erp_supplier_items (
  supplier_item_id                 VARCHAR(64) NOT NULL COMMENT '主键',
  code                             VARCHAR(64) NOT NULL DEFAULT '' COMMENT '编码',
  name                             VARCHAR(128) NOT NULL DEFAULT '' COMMENT '名称',
  status                           VARCHAR(32) NOT NULL DEFAULT '正常' COMMENT '状态',
  qty                              BIGINT NOT NULL DEFAULT 0 COMMENT '数量/值',
  amount                           BIGINT NOT NULL DEFAULT 0 COMMENT '金额(分)',
  ref_id                           VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联ID',
  ref_type                         VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联类型',
  plan_date                        VARCHAR(32) NOT NULL DEFAULT '' COMMENT '计划日期',
  owner                            VARCHAR(64) NOT NULL DEFAULT '' COMMENT '负责人',
  round_no                         INT NOT NULL DEFAULT 0 COMMENT '优化轮次',
  extra                            JSON NULL COMMENT '扩展字段',
  created_at                       DATETIME(3) NULL,
  updated_at                       DATETIME(3) NULL,
  created_by                       VARCHAR(64) NOT NULL DEFAULT '',
  updated_by                       VARCHAR(64) NOT NULL DEFAULT '',
  PRIMARY KEY (supplier_item_id),
  KEY idx_supplier_items_status (status), KEY idx_supplier_items_ref (ref_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='供应商可供物料';

CREATE TABLE IF NOT EXISTS erp_purchase_requisitions (
  purchase_requisition_id          VARCHAR(64) NOT NULL COMMENT '主键',
  code                             VARCHAR(64) NOT NULL DEFAULT '' COMMENT '编码',
  name                             VARCHAR(128) NOT NULL DEFAULT '' COMMENT '名称',
  status                           VARCHAR(32) NOT NULL DEFAULT '正常' COMMENT '状态',
  qty                              BIGINT NOT NULL DEFAULT 0 COMMENT '数量/值',
  amount                           BIGINT NOT NULL DEFAULT 0 COMMENT '金额(分)',
  ref_id                           VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联ID',
  ref_type                         VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联类型',
  plan_date                        VARCHAR(32) NOT NULL DEFAULT '' COMMENT '计划日期',
  owner                            VARCHAR(64) NOT NULL DEFAULT '' COMMENT '负责人',
  round_no                         INT NOT NULL DEFAULT 0 COMMENT '优化轮次',
  extra                            JSON NULL COMMENT '扩展字段',
  created_at                       DATETIME(3) NULL,
  updated_at                       DATETIME(3) NULL,
  created_by                       VARCHAR(64) NOT NULL DEFAULT '',
  updated_by                       VARCHAR(64) NOT NULL DEFAULT '',
  PRIMARY KEY (purchase_requisition_id),
  KEY idx_purchase_requisitions_status (status), KEY idx_purchase_requisitions_ref (ref_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='采购申请';

-- 采购订单复用领域表 erp_purchase_orders（purchase_id 主键），不再生成优化骨架表


CREATE TABLE IF NOT EXISTS erp_goods_receipts (
  goods_receipt_id                 VARCHAR(64) NOT NULL COMMENT '主键',
  code                             VARCHAR(64) NOT NULL DEFAULT '' COMMENT '编码',
  name                             VARCHAR(128) NOT NULL DEFAULT '' COMMENT '名称',
  status                           VARCHAR(32) NOT NULL DEFAULT '正常' COMMENT '状态',
  qty                              BIGINT NOT NULL DEFAULT 0 COMMENT '数量/值',
  amount                           BIGINT NOT NULL DEFAULT 0 COMMENT '金额(分)',
  ref_id                           VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联ID',
  ref_type                         VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联类型',
  plan_date                        VARCHAR(32) NOT NULL DEFAULT '' COMMENT '计划日期',
  owner                            VARCHAR(64) NOT NULL DEFAULT '' COMMENT '负责人',
  round_no                         INT NOT NULL DEFAULT 0 COMMENT '优化轮次',
  extra                            JSON NULL COMMENT '扩展字段',
  created_at                       DATETIME(3) NULL,
  updated_at                       DATETIME(3) NULL,
  created_by                       VARCHAR(64) NOT NULL DEFAULT '',
  updated_by                       VARCHAR(64) NOT NULL DEFAULT '',
  PRIMARY KEY (goods_receipt_id),
  KEY idx_goods_receipts_status (status), KEY idx_goods_receipts_ref (ref_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='收货单';

CREATE TABLE IF NOT EXISTS erp_invoice_receipts (
  invoice_receipt_id               VARCHAR(64) NOT NULL COMMENT '主键',
  code                             VARCHAR(64) NOT NULL DEFAULT '' COMMENT '编码',
  name                             VARCHAR(128) NOT NULL DEFAULT '' COMMENT '名称',
  status                           VARCHAR(32) NOT NULL DEFAULT '正常' COMMENT '状态',
  qty                              BIGINT NOT NULL DEFAULT 0 COMMENT '数量/值',
  amount                           BIGINT NOT NULL DEFAULT 0 COMMENT '金额(分)',
  ref_id                           VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联ID',
  ref_type                         VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联类型',
  plan_date                        VARCHAR(32) NOT NULL DEFAULT '' COMMENT '计划日期',
  owner                            VARCHAR(64) NOT NULL DEFAULT '' COMMENT '负责人',
  round_no                         INT NOT NULL DEFAULT 0 COMMENT '优化轮次',
  extra                            JSON NULL COMMENT '扩展字段',
  created_at                       DATETIME(3) NULL,
  updated_at                       DATETIME(3) NULL,
  created_by                       VARCHAR(64) NOT NULL DEFAULT '',
  updated_by                       VARCHAR(64) NOT NULL DEFAULT '',
  PRIMARY KEY (invoice_receipt_id),
  KEY idx_invoice_receipts_status (status), KEY idx_invoice_receipts_ref (ref_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='发票校验';

CREATE TABLE IF NOT EXISTS erp_purchase_advance_notices (
  purchase_advance_notice_id       VARCHAR(64) NOT NULL COMMENT '主键',
  code                             VARCHAR(64) NOT NULL DEFAULT '' COMMENT '编码',
  name                             VARCHAR(128) NOT NULL DEFAULT '' COMMENT '名称',
  status                           VARCHAR(32) NOT NULL DEFAULT '正常' COMMENT '状态',
  qty                              BIGINT NOT NULL DEFAULT 0 COMMENT '数量/值',
  amount                           BIGINT NOT NULL DEFAULT 0 COMMENT '金额(分)',
  ref_id                           VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联ID',
  ref_type                         VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联类型',
  plan_date                        VARCHAR(32) NOT NULL DEFAULT '' COMMENT '计划日期',
  owner                            VARCHAR(64) NOT NULL DEFAULT '' COMMENT '负责人',
  round_no                         INT NOT NULL DEFAULT 0 COMMENT '优化轮次',
  extra                            JSON NULL COMMENT '扩展字段',
  created_at                       DATETIME(3) NULL,
  updated_at                       DATETIME(3) NULL,
  created_by                       VARCHAR(64) NOT NULL DEFAULT '',
  updated_by                       VARCHAR(64) NOT NULL DEFAULT '',
  PRIMARY KEY (purchase_advance_notice_id),
  KEY idx_purchase_advance_notices_status (status), KEY idx_purchase_advance_notices_ref (ref_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='到货预警';

CREATE TABLE IF NOT EXISTS erp_supplier_scorecards (
  supplier_scorecard_id            VARCHAR(64) NOT NULL COMMENT '主键',
  code                             VARCHAR(64) NOT NULL DEFAULT '' COMMENT '编码',
  name                             VARCHAR(128) NOT NULL DEFAULT '' COMMENT '名称',
  status                           VARCHAR(32) NOT NULL DEFAULT '正常' COMMENT '状态',
  qty                              BIGINT NOT NULL DEFAULT 0 COMMENT '数量/值',
  amount                           BIGINT NOT NULL DEFAULT 0 COMMENT '金额(分)',
  ref_id                           VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联ID',
  ref_type                         VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联类型',
  plan_date                        VARCHAR(32) NOT NULL DEFAULT '' COMMENT '计划日期',
  owner                            VARCHAR(64) NOT NULL DEFAULT '' COMMENT '负责人',
  round_no                         INT NOT NULL DEFAULT 0 COMMENT '优化轮次',
  extra                            JSON NULL COMMENT '扩展字段',
  created_at                       DATETIME(3) NULL,
  updated_at                       DATETIME(3) NULL,
  created_by                       VARCHAR(64) NOT NULL DEFAULT '',
  updated_by                       VARCHAR(64) NOT NULL DEFAULT '',
  PRIMARY KEY (supplier_scorecard_id),
  KEY idx_supplier_scorecards_status (status), KEY idx_supplier_scorecards_ref (ref_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='供应商绩效';

CREATE TABLE IF NOT EXISTS erp_item_costs (
  item_cost_id                     VARCHAR(64) NOT NULL COMMENT '主键',
  code                             VARCHAR(64) NOT NULL DEFAULT '' COMMENT '编码',
  name                             VARCHAR(128) NOT NULL DEFAULT '' COMMENT '名称',
  status                           VARCHAR(32) NOT NULL DEFAULT '正常' COMMENT '状态',
  qty                              BIGINT NOT NULL DEFAULT 0 COMMENT '数量/值',
  amount                           BIGINT NOT NULL DEFAULT 0 COMMENT '金额(分)',
  ref_id                           VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联ID',
  ref_type                         VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联类型',
  plan_date                        VARCHAR(32) NOT NULL DEFAULT '' COMMENT '计划日期',
  owner                            VARCHAR(64) NOT NULL DEFAULT '' COMMENT '负责人',
  round_no                         INT NOT NULL DEFAULT 0 COMMENT '优化轮次',
  extra                            JSON NULL COMMENT '扩展字段',
  created_at                       DATETIME(3) NULL,
  updated_at                       DATETIME(3) NULL,
  created_by                       VARCHAR(64) NOT NULL DEFAULT '',
  updated_by                       VARCHAR(64) NOT NULL DEFAULT '',
  PRIMARY KEY (item_cost_id),
  KEY idx_item_costs_status (status), KEY idx_item_costs_ref (ref_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='物料成本';

CREATE TABLE IF NOT EXISTS erp_costing_methods (
  costing_method_id                VARCHAR(64) NOT NULL COMMENT '主键',
  code                             VARCHAR(64) NOT NULL DEFAULT '' COMMENT '编码',
  name                             VARCHAR(128) NOT NULL DEFAULT '' COMMENT '名称',
  status                           VARCHAR(32) NOT NULL DEFAULT '正常' COMMENT '状态',
  qty                              BIGINT NOT NULL DEFAULT 0 COMMENT '数量/值',
  amount                           BIGINT NOT NULL DEFAULT 0 COMMENT '金额(分)',
  ref_id                           VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联ID',
  ref_type                         VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联类型',
  plan_date                        VARCHAR(32) NOT NULL DEFAULT '' COMMENT '计划日期',
  owner                            VARCHAR(64) NOT NULL DEFAULT '' COMMENT '负责人',
  round_no                         INT NOT NULL DEFAULT 0 COMMENT '优化轮次',
  extra                            JSON NULL COMMENT '扩展字段',
  created_at                       DATETIME(3) NULL,
  updated_at                       DATETIME(3) NULL,
  created_by                       VARCHAR(64) NOT NULL DEFAULT '',
  updated_by                       VARCHAR(64) NOT NULL DEFAULT '',
  PRIMARY KEY (costing_method_id),
  KEY idx_costing_methods_status (status), KEY idx_costing_methods_ref (ref_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='成本核算方法';

CREATE TABLE IF NOT EXISTS erp_cost_centers (
  cost_center_id                   VARCHAR(64) NOT NULL COMMENT '主键',
  code                             VARCHAR(64) NOT NULL DEFAULT '' COMMENT '编码',
  name                             VARCHAR(128) NOT NULL DEFAULT '' COMMENT '名称',
  status                           VARCHAR(32) NOT NULL DEFAULT '正常' COMMENT '状态',
  qty                              BIGINT NOT NULL DEFAULT 0 COMMENT '数量/值',
  amount                           BIGINT NOT NULL DEFAULT 0 COMMENT '金额(分)',
  ref_id                           VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联ID',
  ref_type                         VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联类型',
  plan_date                        VARCHAR(32) NOT NULL DEFAULT '' COMMENT '计划日期',
  owner                            VARCHAR(64) NOT NULL DEFAULT '' COMMENT '负责人',
  round_no                         INT NOT NULL DEFAULT 0 COMMENT '优化轮次',
  extra                            JSON NULL COMMENT '扩展字段',
  created_at                       DATETIME(3) NULL,
  updated_at                       DATETIME(3) NULL,
  created_by                       VARCHAR(64) NOT NULL DEFAULT '',
  updated_by                       VARCHAR(64) NOT NULL DEFAULT '',
  PRIMARY KEY (cost_center_id),
  KEY idx_cost_centers_status (status), KEY idx_cost_centers_ref (ref_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='成本中心';

CREATE TABLE IF NOT EXISTS erp_activity_types (
  activity_type_id                 VARCHAR(64) NOT NULL COMMENT '主键',
  code                             VARCHAR(64) NOT NULL DEFAULT '' COMMENT '编码',
  name                             VARCHAR(128) NOT NULL DEFAULT '' COMMENT '名称',
  status                           VARCHAR(32) NOT NULL DEFAULT '正常' COMMENT '状态',
  qty                              BIGINT NOT NULL DEFAULT 0 COMMENT '数量/值',
  amount                           BIGINT NOT NULL DEFAULT 0 COMMENT '金额(分)',
  ref_id                           VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联ID',
  ref_type                         VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联类型',
  plan_date                        VARCHAR(32) NOT NULL DEFAULT '' COMMENT '计划日期',
  owner                            VARCHAR(64) NOT NULL DEFAULT '' COMMENT '负责人',
  round_no                         INT NOT NULL DEFAULT 0 COMMENT '优化轮次',
  extra                            JSON NULL COMMENT '扩展字段',
  created_at                       DATETIME(3) NULL,
  updated_at                       DATETIME(3) NULL,
  created_by                       VARCHAR(64) NOT NULL DEFAULT '',
  updated_by                       VARCHAR(64) NOT NULL DEFAULT '',
  PRIMARY KEY (activity_type_id),
  KEY idx_activity_types_status (status), KEY idx_activity_types_ref (ref_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='作业类型';

CREATE TABLE IF NOT EXISTS erp_overhead_allocations (
  overhead_allocation_id           VARCHAR(64) NOT NULL COMMENT '主键',
  code                             VARCHAR(64) NOT NULL DEFAULT '' COMMENT '编码',
  name                             VARCHAR(128) NOT NULL DEFAULT '' COMMENT '名称',
  status                           VARCHAR(32) NOT NULL DEFAULT '正常' COMMENT '状态',
  qty                              BIGINT NOT NULL DEFAULT 0 COMMENT '数量/值',
  amount                           BIGINT NOT NULL DEFAULT 0 COMMENT '金额(分)',
  ref_id                           VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联ID',
  ref_type                         VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联类型',
  plan_date                        VARCHAR(32) NOT NULL DEFAULT '' COMMENT '计划日期',
  owner                            VARCHAR(64) NOT NULL DEFAULT '' COMMENT '负责人',
  round_no                         INT NOT NULL DEFAULT 0 COMMENT '优化轮次',
  extra                            JSON NULL COMMENT '扩展字段',
  created_at                       DATETIME(3) NULL,
  updated_at                       DATETIME(3) NULL,
  created_by                       VARCHAR(64) NOT NULL DEFAULT '',
  updated_by                       VARCHAR(64) NOT NULL DEFAULT '',
  PRIMARY KEY (overhead_allocation_id),
  KEY idx_overhead_allocations_status (status), KEY idx_overhead_allocations_ref (ref_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='制造费用分摊';

CREATE TABLE IF NOT EXISTS erp_profitability_analyses (
  profitability_analyse_id         VARCHAR(64) NOT NULL COMMENT '主键',
  code                             VARCHAR(64) NOT NULL DEFAULT '' COMMENT '编码',
  name                             VARCHAR(128) NOT NULL DEFAULT '' COMMENT '名称',
  status                           VARCHAR(32) NOT NULL DEFAULT '正常' COMMENT '状态',
  qty                              BIGINT NOT NULL DEFAULT 0 COMMENT '数量/值',
  amount                           BIGINT NOT NULL DEFAULT 0 COMMENT '金额(分)',
  ref_id                           VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联ID',
  ref_type                         VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联类型',
  plan_date                        VARCHAR(32) NOT NULL DEFAULT '' COMMENT '计划日期',
  owner                            VARCHAR(64) NOT NULL DEFAULT '' COMMENT '负责人',
  round_no                         INT NOT NULL DEFAULT 0 COMMENT '优化轮次',
  extra                            JSON NULL COMMENT '扩展字段',
  created_at                       DATETIME(3) NULL,
  updated_at                       DATETIME(3) NULL,
  created_by                       VARCHAR(64) NOT NULL DEFAULT '',
  updated_by                       VARCHAR(64) NOT NULL DEFAULT '',
  PRIMARY KEY (profitability_analyse_id),
  KEY idx_profitability_analyses_status (status), KEY idx_profitability_analyses_ref (ref_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='毛利分析';

CREATE TABLE IF NOT EXISTS erp_ai_tool_permissions (
  ai_tool_permission_id            VARCHAR(64) NOT NULL COMMENT '主键',
  code                             VARCHAR(64) NOT NULL DEFAULT '' COMMENT '编码',
  name                             VARCHAR(128) NOT NULL DEFAULT '' COMMENT '名称',
  status                           VARCHAR(32) NOT NULL DEFAULT '正常' COMMENT '状态',
  qty                              BIGINT NOT NULL DEFAULT 0 COMMENT '数量/值',
  amount                           BIGINT NOT NULL DEFAULT 0 COMMENT '金额(分)',
  ref_id                           VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联ID',
  ref_type                         VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联类型',
  plan_date                        VARCHAR(32) NOT NULL DEFAULT '' COMMENT '计划日期',
  owner                            VARCHAR(64) NOT NULL DEFAULT '' COMMENT '负责人',
  round_no                         INT NOT NULL DEFAULT 0 COMMENT '优化轮次',
  extra                            JSON NULL COMMENT '扩展字段',
  created_at                       DATETIME(3) NULL,
  updated_at                       DATETIME(3) NULL,
  created_by                       VARCHAR(64) NOT NULL DEFAULT '',
  updated_by                       VARCHAR(64) NOT NULL DEFAULT '',
  PRIMARY KEY (ai_tool_permission_id),
  KEY idx_ai_tool_permissions_status (status), KEY idx_ai_tool_permissions_ref (ref_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='AI工具权限';

CREATE TABLE IF NOT EXISTS erp_ai_tool_audit (
  ai_tool_audit_id                 VARCHAR(64) NOT NULL COMMENT '主键',
  code                             VARCHAR(64) NOT NULL DEFAULT '' COMMENT '编码',
  name                             VARCHAR(128) NOT NULL DEFAULT '' COMMENT '名称',
  status                           VARCHAR(32) NOT NULL DEFAULT '正常' COMMENT '状态',
  qty                              BIGINT NOT NULL DEFAULT 0 COMMENT '数量/值',
  amount                           BIGINT NOT NULL DEFAULT 0 COMMENT '金额(分)',
  ref_id                           VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联ID',
  ref_type                         VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联类型',
  plan_date                        VARCHAR(32) NOT NULL DEFAULT '' COMMENT '计划日期',
  owner                            VARCHAR(64) NOT NULL DEFAULT '' COMMENT '负责人',
  round_no                         INT NOT NULL DEFAULT 0 COMMENT '优化轮次',
  extra                            JSON NULL COMMENT '扩展字段',
  created_at                       DATETIME(3) NULL,
  updated_at                       DATETIME(3) NULL,
  created_by                       VARCHAR(64) NOT NULL DEFAULT '',
  updated_by                       VARCHAR(64) NOT NULL DEFAULT '',
  PRIMARY KEY (ai_tool_audit_id),
  KEY idx_ai_tool_audit_status (status), KEY idx_ai_tool_audit_ref (ref_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='AI调用审计';

CREATE TABLE IF NOT EXISTS erp_ai_usage_quotas (
  ai_usage_quota_id                VARCHAR(64) NOT NULL COMMENT '主键',
  code                             VARCHAR(64) NOT NULL DEFAULT '' COMMENT '编码',
  name                             VARCHAR(128) NOT NULL DEFAULT '' COMMENT '名称',
  status                           VARCHAR(32) NOT NULL DEFAULT '正常' COMMENT '状态',
  qty                              BIGINT NOT NULL DEFAULT 0 COMMENT '数量/值',
  amount                           BIGINT NOT NULL DEFAULT 0 COMMENT '金额(分)',
  ref_id                           VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联ID',
  ref_type                         VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联类型',
  plan_date                        VARCHAR(32) NOT NULL DEFAULT '' COMMENT '计划日期',
  owner                            VARCHAR(64) NOT NULL DEFAULT '' COMMENT '负责人',
  round_no                         INT NOT NULL DEFAULT 0 COMMENT '优化轮次',
  extra                            JSON NULL COMMENT '扩展字段',
  created_at                       DATETIME(3) NULL,
  updated_at                       DATETIME(3) NULL,
  created_by                       VARCHAR(64) NOT NULL DEFAULT '',
  updated_by                       VARCHAR(64) NOT NULL DEFAULT '',
  PRIMARY KEY (ai_usage_quota_id),
  KEY idx_ai_usage_quotas_status (status), KEY idx_ai_usage_quotas_ref (ref_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='AI使用配额';

CREATE TABLE IF NOT EXISTS erp_knowledge_access_policies (
  knowledge_access_policie_id      VARCHAR(64) NOT NULL COMMENT '主键',
  code                             VARCHAR(64) NOT NULL DEFAULT '' COMMENT '编码',
  name                             VARCHAR(128) NOT NULL DEFAULT '' COMMENT '名称',
  status                           VARCHAR(32) NOT NULL DEFAULT '正常' COMMENT '状态',
  qty                              BIGINT NOT NULL DEFAULT 0 COMMENT '数量/值',
  amount                           BIGINT NOT NULL DEFAULT 0 COMMENT '金额(分)',
  ref_id                           VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联ID',
  ref_type                         VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联类型',
  plan_date                        VARCHAR(32) NOT NULL DEFAULT '' COMMENT '计划日期',
  owner                            VARCHAR(64) NOT NULL DEFAULT '' COMMENT '负责人',
  round_no                         INT NOT NULL DEFAULT 0 COMMENT '优化轮次',
  extra                            JSON NULL COMMENT '扩展字段',
  created_at                       DATETIME(3) NULL,
  updated_at                       DATETIME(3) NULL,
  created_by                       VARCHAR(64) NOT NULL DEFAULT '',
  updated_by                       VARCHAR(64) NOT NULL DEFAULT '',
  PRIMARY KEY (knowledge_access_policie_id),
  KEY idx_knowledge_access_policies_status (status), KEY idx_knowledge_access_policies_ref (ref_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='知识库访问策略';

CREATE TABLE IF NOT EXISTS erp_notifications (
  notification_id                  VARCHAR(64) NOT NULL COMMENT '主键',
  code                             VARCHAR(64) NOT NULL DEFAULT '' COMMENT '编码',
  name                             VARCHAR(128) NOT NULL DEFAULT '' COMMENT '名称',
  status                           VARCHAR(32) NOT NULL DEFAULT '正常' COMMENT '状态',
  qty                              BIGINT NOT NULL DEFAULT 0 COMMENT '数量/值',
  amount                           BIGINT NOT NULL DEFAULT 0 COMMENT '金额(分)',
  ref_id                           VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联ID',
  ref_type                         VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联类型',
  plan_date                        VARCHAR(32) NOT NULL DEFAULT '' COMMENT '计划日期',
  owner                            VARCHAR(64) NOT NULL DEFAULT '' COMMENT '负责人',
  round_no                         INT NOT NULL DEFAULT 0 COMMENT '优化轮次',
  extra                            JSON NULL COMMENT '扩展字段',
  created_at                       DATETIME(3) NULL,
  updated_at                       DATETIME(3) NULL,
  created_by                       VARCHAR(64) NOT NULL DEFAULT '',
  updated_by                       VARCHAR(64) NOT NULL DEFAULT '',
  PRIMARY KEY (notification_id),
  KEY idx_notifications_status (status), KEY idx_notifications_ref (ref_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='通知中心';

CREATE TABLE IF NOT EXISTS erp_import_jobs (
  import_job_id                    VARCHAR(64) NOT NULL COMMENT '主键',
  code                             VARCHAR(64) NOT NULL DEFAULT '' COMMENT '编码',
  name                             VARCHAR(128) NOT NULL DEFAULT '' COMMENT '名称',
  status                           VARCHAR(32) NOT NULL DEFAULT '正常' COMMENT '状态',
  qty                              BIGINT NOT NULL DEFAULT 0 COMMENT '数量/值',
  amount                           BIGINT NOT NULL DEFAULT 0 COMMENT '金额(分)',
  ref_id                           VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联ID',
  ref_type                         VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联类型',
  plan_date                        VARCHAR(32) NOT NULL DEFAULT '' COMMENT '计划日期',
  owner                            VARCHAR(64) NOT NULL DEFAULT '' COMMENT '负责人',
  round_no                         INT NOT NULL DEFAULT 0 COMMENT '优化轮次',
  extra                            JSON NULL COMMENT '扩展字段',
  created_at                       DATETIME(3) NULL,
  updated_at                       DATETIME(3) NULL,
  created_by                       VARCHAR(64) NOT NULL DEFAULT '',
  updated_by                       VARCHAR(64) NOT NULL DEFAULT '',
  PRIMARY KEY (import_job_id),
  KEY idx_import_jobs_status (status), KEY idx_import_jobs_ref (ref_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='导入任务';

CREATE TABLE IF NOT EXISTS erp_audit_log_views (
  audit_log_view_id                VARCHAR(64) NOT NULL COMMENT '主键',
  code                             VARCHAR(64) NOT NULL DEFAULT '' COMMENT '编码',
  name                             VARCHAR(128) NOT NULL DEFAULT '' COMMENT '名称',
  status                           VARCHAR(32) NOT NULL DEFAULT '正常' COMMENT '状态',
  qty                              BIGINT NOT NULL DEFAULT 0 COMMENT '数量/值',
  amount                           BIGINT NOT NULL DEFAULT 0 COMMENT '金额(分)',
  ref_id                           VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联ID',
  ref_type                         VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联类型',
  plan_date                        VARCHAR(32) NOT NULL DEFAULT '' COMMENT '计划日期',
  owner                            VARCHAR(64) NOT NULL DEFAULT '' COMMENT '负责人',
  round_no                         INT NOT NULL DEFAULT 0 COMMENT '优化轮次',
  extra                            JSON NULL COMMENT '扩展字段',
  created_at                       DATETIME(3) NULL,
  updated_at                       DATETIME(3) NULL,
  created_by                       VARCHAR(64) NOT NULL DEFAULT '',
  updated_by                       VARCHAR(64) NOT NULL DEFAULT '',
  PRIMARY KEY (audit_log_view_id),
  KEY idx_audit_log_views_status (status), KEY idx_audit_log_views_ref (ref_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='审计日志';

CREATE TABLE IF NOT EXISTS erp_i18n_resources (
  i18n_resource_id                 VARCHAR(64) NOT NULL COMMENT '主键',
  code                             VARCHAR(64) NOT NULL DEFAULT '' COMMENT '编码',
  name                             VARCHAR(128) NOT NULL DEFAULT '' COMMENT '名称',
  status                           VARCHAR(32) NOT NULL DEFAULT '正常' COMMENT '状态',
  qty                              BIGINT NOT NULL DEFAULT 0 COMMENT '数量/值',
  amount                           BIGINT NOT NULL DEFAULT 0 COMMENT '金额(分)',
  ref_id                           VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联ID',
  ref_type                         VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联类型',
  plan_date                        VARCHAR(32) NOT NULL DEFAULT '' COMMENT '计划日期',
  owner                            VARCHAR(64) NOT NULL DEFAULT '' COMMENT '负责人',
  round_no                         INT NOT NULL DEFAULT 0 COMMENT '优化轮次',
  extra                            JSON NULL COMMENT '扩展字段',
  created_at                       DATETIME(3) NULL,
  updated_at                       DATETIME(3) NULL,
  created_by                       VARCHAR(64) NOT NULL DEFAULT '',
  updated_by                       VARCHAR(64) NOT NULL DEFAULT '',
  PRIMARY KEY (i18n_resource_id),
  KEY idx_i18n_resources_status (status), KEY idx_i18n_resources_ref (ref_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='多语言资源';

CREATE TABLE IF NOT EXISTS erp_webhook_subscriptions (
  webhook_subscription_id          VARCHAR(64) NOT NULL COMMENT '主键',
  code                             VARCHAR(64) NOT NULL DEFAULT '' COMMENT '编码',
  name                             VARCHAR(128) NOT NULL DEFAULT '' COMMENT '名称',
  status                           VARCHAR(32) NOT NULL DEFAULT '正常' COMMENT '状态',
  qty                              BIGINT NOT NULL DEFAULT 0 COMMENT '数量/值',
  amount                           BIGINT NOT NULL DEFAULT 0 COMMENT '金额(分)',
  ref_id                           VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联ID',
  ref_type                         VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联类型',
  plan_date                        VARCHAR(32) NOT NULL DEFAULT '' COMMENT '计划日期',
  owner                            VARCHAR(64) NOT NULL DEFAULT '' COMMENT '负责人',
  round_no                         INT NOT NULL DEFAULT 0 COMMENT '优化轮次',
  extra                            JSON NULL COMMENT '扩展字段',
  created_at                       DATETIME(3) NULL,
  updated_at                       DATETIME(3) NULL,
  created_by                       VARCHAR(64) NOT NULL DEFAULT '',
  updated_by                       VARCHAR(64) NOT NULL DEFAULT '',
  PRIMARY KEY (webhook_subscription_id),
  KEY idx_webhook_subscriptions_status (status), KEY idx_webhook_subscriptions_ref (ref_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='Webhook订阅';

CREATE TABLE IF NOT EXISTS erp_event_outboxes (
  event_outboxe_id                 VARCHAR(64) NOT NULL COMMENT '主键',
  code                             VARCHAR(64) NOT NULL DEFAULT '' COMMENT '编码',
  name                             VARCHAR(128) NOT NULL DEFAULT '' COMMENT '名称',
  status                           VARCHAR(32) NOT NULL DEFAULT '正常' COMMENT '状态',
  qty                              BIGINT NOT NULL DEFAULT 0 COMMENT '数量/值',
  amount                           BIGINT NOT NULL DEFAULT 0 COMMENT '金额(分)',
  ref_id                           VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联ID',
  ref_type                         VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联类型',
  plan_date                        VARCHAR(32) NOT NULL DEFAULT '' COMMENT '计划日期',
  owner                            VARCHAR(64) NOT NULL DEFAULT '' COMMENT '负责人',
  round_no                         INT NOT NULL DEFAULT 0 COMMENT '优化轮次',
  extra                            JSON NULL COMMENT '扩展字段',
  created_at                       DATETIME(3) NULL,
  updated_at                       DATETIME(3) NULL,
  created_by                       VARCHAR(64) NOT NULL DEFAULT '',
  updated_by                       VARCHAR(64) NOT NULL DEFAULT '',
  PRIMARY KEY (event_outboxe_id),
  KEY idx_event_outboxes_status (status), KEY idx_event_outboxes_ref (ref_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='事件外发';

CREATE TABLE IF NOT EXISTS erp_sso_configs (
  sso_config_id                    VARCHAR(64) NOT NULL COMMENT '主键',
  code                             VARCHAR(64) NOT NULL DEFAULT '' COMMENT '编码',
  name                             VARCHAR(128) NOT NULL DEFAULT '' COMMENT '名称',
  status                           VARCHAR(32) NOT NULL DEFAULT '正常' COMMENT '状态',
  qty                              BIGINT NOT NULL DEFAULT 0 COMMENT '数量/值',
  amount                           BIGINT NOT NULL DEFAULT 0 COMMENT '金额(分)',
  ref_id                           VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联ID',
  ref_type                         VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联类型',
  plan_date                        VARCHAR(32) NOT NULL DEFAULT '' COMMENT '计划日期',
  owner                            VARCHAR(64) NOT NULL DEFAULT '' COMMENT '负责人',
  round_no                         INT NOT NULL DEFAULT 0 COMMENT '优化轮次',
  extra                            JSON NULL COMMENT '扩展字段',
  created_at                       DATETIME(3) NULL,
  updated_at                       DATETIME(3) NULL,
  created_by                       VARCHAR(64) NOT NULL DEFAULT '',
  updated_by                       VARCHAR(64) NOT NULL DEFAULT '',
  PRIMARY KEY (sso_config_id),
  KEY idx_sso_configs_status (status), KEY idx_sso_configs_ref (ref_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='单点登录配置';

CREATE TABLE IF NOT EXISTS erp_api_keys (
  api_key_id                       VARCHAR(64) NOT NULL COMMENT '主键',
  code                             VARCHAR(64) NOT NULL DEFAULT '' COMMENT '编码',
  name                             VARCHAR(128) NOT NULL DEFAULT '' COMMENT '名称',
  status                           VARCHAR(32) NOT NULL DEFAULT '正常' COMMENT '状态',
  qty                              BIGINT NOT NULL DEFAULT 0 COMMENT '数量/值',
  amount                           BIGINT NOT NULL DEFAULT 0 COMMENT '金额(分)',
  ref_id                           VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联ID',
  ref_type                         VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联类型',
  plan_date                        VARCHAR(32) NOT NULL DEFAULT '' COMMENT '计划日期',
  owner                            VARCHAR(64) NOT NULL DEFAULT '' COMMENT '负责人',
  round_no                         INT NOT NULL DEFAULT 0 COMMENT '优化轮次',
  extra                            JSON NULL COMMENT '扩展字段',
  created_at                       DATETIME(3) NULL,
  updated_at                       DATETIME(3) NULL,
  created_by                       VARCHAR(64) NOT NULL DEFAULT '',
  updated_by                       VARCHAR(64) NOT NULL DEFAULT '',
  PRIMARY KEY (api_key_id),
  KEY idx_api_keys_status (status), KEY idx_api_keys_ref (ref_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='开放平台密钥';

CREATE TABLE IF NOT EXISTS erp_barcode_inputs (
  barcode_input_id                 VARCHAR(64) NOT NULL COMMENT '主键',
  code                             VARCHAR(64) NOT NULL DEFAULT '' COMMENT '编码',
  name                             VARCHAR(128) NOT NULL DEFAULT '' COMMENT '名称',
  status                           VARCHAR(32) NOT NULL DEFAULT '正常' COMMENT '状态',
  qty                              BIGINT NOT NULL DEFAULT 0 COMMENT '数量/值',
  amount                           BIGINT NOT NULL DEFAULT 0 COMMENT '金额(分)',
  ref_id                           VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联ID',
  ref_type                         VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联类型',
  plan_date                        VARCHAR(32) NOT NULL DEFAULT '' COMMENT '计划日期',
  owner                            VARCHAR(64) NOT NULL DEFAULT '' COMMENT '负责人',
  round_no                         INT NOT NULL DEFAULT 0 COMMENT '优化轮次',
  extra                            JSON NULL COMMENT '扩展字段',
  created_at                       DATETIME(3) NULL,
  updated_at                       DATETIME(3) NULL,
  created_by                       VARCHAR(64) NOT NULL DEFAULT '',
  updated_by                       VARCHAR(64) NOT NULL DEFAULT '',
  PRIMARY KEY (barcode_input_id),
  KEY idx_barcode_inputs_status (status), KEY idx_barcode_inputs_ref (ref_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='条码采集';

-- ---------------------- 出库单（v5 全链路可追溯）------------------------------
-- 存量库升级由 MysqlStore.migrateAuditColumns() 按 TableSpecs 自动补列；
-- 此处 CREATE TABLE IF NOT EXISTS 保证新库/旧库都能安全执行。
CREATE TABLE IF NOT EXISTS erp_outbound_orders (
  outbound_id    VARCHAR(64)  NOT NULL COMMENT '出库单ID',
  outbound_no    VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '出库单号（业务可读）',
  source_type    VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '来源类型 material_issue/sales_order/manual',
  source_id      VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '来源单据ID',
  product_id     VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '出库物料/成品ID',
  qty            INT          NOT NULL DEFAULT 0 COMMENT '出库数量',
  warehouse      VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '仓库',
  status         VARCHAR(32)  NOT NULL DEFAULT 'pending' COMMENT 'pending/done/cancelled',
  operator       VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '确认操作人',
  issue_id       VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '领用单ID（生产领料）',
  sales_order_id VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '销售单ID（销售发货）',
  logistics_id   VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '物流单ID（销售发货）',
  workorder_id   VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '工单ID（生产领料）',
  remark         VARCHAR(512) NOT NULL DEFAULT '' COMMENT '备注',
  extra          JSON NULL COMMENT '扩展字段（幂等键/库存是否已过账等）',
  created_at     DATETIME(3) NULL COMMENT '创建时间',
  updated_at     DATETIME(3) NULL COMMENT '更新时间',
  created_by     VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '创建人ID',
  updated_by     VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '修改人ID',
  PRIMARY KEY (outbound_id),
  KEY idx_outbound_no (outbound_no),
  KEY idx_outbound_source (source_type, source_id),
  KEY idx_outbound_issue (issue_id),
  KEY idx_outbound_sales (sales_order_id),
  KEY idx_outbound_logistics (logistics_id),
  KEY idx_outbound_status (status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='出库单';

-- ---------------------- 集成 API Key（外部系统长期凭证，v5.1）------------------------------
-- 明文仅在创建时返回一次，数据库只存 SHA-256 哈希；绑定用户身份，沿用其角色与数据范围。
CREATE TABLE IF NOT EXISTS erp_integration_api_keys (
  key_id          VARCHAR(64)  NOT NULL COMMENT '密钥ID',
  name            VARCHAR(128) NOT NULL DEFAULT '' COMMENT '密钥名称（如 Dify工作流）',
  key_prefix      VARCHAR(32)  NOT NULL DEFAULT '' COMMENT '明文前缀（便于识别，非敏感）',
  key_hash        VARCHAR(128) NOT NULL DEFAULT '' COMMENT 'SHA-256哈希（不存明文）',
  user_id         VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '绑定用户ID（继承其角色/数据范围）',
  status          VARCHAR(32)  NOT NULL DEFAULT 'active' COMMENT 'active/revoked',
  expires_at      DATETIME(3)  NULL COMMENT '过期时间，NULL=永不过期',
  last_used_at    DATETIME(3)  NULL COMMENT '最后使用时间',
  scope           VARCHAR(128) NOT NULL DEFAULT '' COMMENT '允许的接口范围说明（备注用）',
  remark          VARCHAR(512) NOT NULL DEFAULT '' COMMENT '备注',
  extra           JSON NULL COMMENT '扩展字段（RecordStore 通用列，必填）',
  created_at      DATETIME(3)  NULL,
  updated_at      DATETIME(3)  NULL,
  created_by      VARCHAR(64)  NOT NULL DEFAULT '',
  updated_by      VARCHAR(64)  NOT NULL DEFAULT '',
  PRIMARY KEY (key_id),
  KEY idx_iak_hash (key_hash),
  KEY idx_iak_status (status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='集成API密钥';

-- ---------------------- 登录会话（持久化令牌，重启不失效，v5.2）------------------------------
CREATE TABLE IF NOT EXISTS erp_user_sessions (
  session_id     VARCHAR(64)  NOT NULL COMMENT '会话/令牌ID',
  user_id        VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '用户ID',
  expires_at     DATETIME(3)  NULL COMMENT '过期时间',
  last_used_at   DATETIME(3)  NULL COMMENT '最后使用时间',
  status         VARCHAR(32)  NOT NULL DEFAULT 'active' COMMENT 'active/revoked',
  extra          JSON NULL COMMENT '扩展字段（RecordStore 通用列，必填）',
  created_at     DATETIME(3)  NULL,
  updated_at     DATETIME(3)  NULL,
  created_by     VARCHAR(64)  NOT NULL DEFAULT '',
  updated_by     VARCHAR(64)  NOT NULL DEFAULT '',
  PRIMARY KEY (session_id),
  KEY idx_session_user (user_id),
  KEY idx_session_status (status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='登录会话';
