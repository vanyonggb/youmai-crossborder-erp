USE `youmai_crossborder_erp`;

-- =====================================================================
-- 优脉云跨境 ERP V2.0 企业级扩展表（采购 PO / 头程物流 / 售后 RMA / 尾程轨迹 / 全局 AOP 审计）
-- =====================================================================

-- 1. 扩展海外仓库存表：增加头程在途库存与退货残次品库存
SET @col1 = (SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA='youmai_crossborder_erp' AND TABLE_NAME='inv_overseas_stock' AND COLUMN_NAME='in_transit_stock');
SET @sql1 = IF(@col1=0, 'ALTER TABLE `inv_overseas_stock` ADD COLUMN `in_transit_stock` INT NOT NULL DEFAULT 0 COMMENT ''头程海空运在途库存'' AFTER `available_stock`, ADD COLUMN `defective_stock` INT NOT NULL DEFAULT 0 COMMENT ''海外仓退货质检残次品库存'' AFTER `in_transit_stock`', 'SELECT 1');
PREPARE s1 FROM @sql1; EXECUTE s1; DEALLOCATE PREPARE s1;

-- 2. 扩展尾程物流表：支持 15 天未妥投发起海外仓 Claim 开查状态
SET @col2 = (SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA='youmai_crossborder_erp' AND TABLE_NAME='oms_shipment_info' AND COLUMN_NAME='claim_status');
SET @sql2 = IF(@col2=0, 'ALTER TABLE `oms_shipment_info` ADD COLUMN `claim_status` VARCHAR(32) NOT NULL DEFAULT ''NONE'' COMMENT ''NONE/CLAIM_OPEN/COMPENSATED'' AFTER `platform_callback_status`, ADD COLUMN `claim_remark` VARCHAR(255) DEFAULT '''' AFTER `claim_status`', 'SELECT 1');
PREPARE s2 FROM @sql2; EXECUTE s2; DEALLOCATE PREPARE s2;

-- 3. 扩展 SKU 主数据表：增加单件头程均摊成本与日均基准销量
SET @col3 = (SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA='youmai_crossborder_erp' AND TABLE_NAME='mdm_product_sku' AND COLUMN_NAME='head_freight_cny');
SET @sql3 = IF(@col3=0, 'ALTER TABLE `mdm_product_sku` ADD COLUMN `head_freight_cny` DECIMAL(10,2) NOT NULL DEFAULT 12.00 COMMENT ''单件头程均摊运费(CNY)'' AFTER `purchase_cost_cny`, ADD COLUMN `avg_daily_sales` DECIMAL(8,2) NOT NULL DEFAULT 4.50 COMMENT ''近30天加权日均销量(ADS)'' AFTER `head_freight_cny`', 'SELECT 1');
PREPARE s3 FROM @sql3; EXECUTE s3; DEALLOCATE PREPARE s3;

-- 4. 供应商主数据表
CREATE TABLE IF NOT EXISTS `scm_supplier` (
    `id` BIGINT PRIMARY KEY AUTO_INCREMENT,
    `tenant_id` BIGINT NOT NULL DEFAULT 1,
    `supplier_code` VARCHAR(32) NOT NULL,
    `supplier_name` VARCHAR(128) NOT NULL,
    `contact_name` VARCHAR(64) NOT NULL,
    `contact_phone` VARCHAR(32) NOT NULL,
    `city` VARCHAR(64) NOT NULL,
    `lead_time_days` INT NOT NULL DEFAULT 7 COMMENT '工厂生产交付周期(天)',
    `payment_terms` VARCHAR(64) NOT NULL DEFAULT '30%定金+验货尾款',
    `rating` DECIMAL(3,1) NOT NULL DEFAULT 4.8,
    `status` TINYINT NOT NULL DEFAULT 1,
    `create_time` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE KEY `uk_tenant_sup_code` (`tenant_id`, `supplier_code`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='供应链国内工厂与供应商表';

-- 5. 国内采购单表 (PO)
CREATE TABLE IF NOT EXISTS `scm_purchase_order` (
    `id` BIGINT PRIMARY KEY AUTO_INCREMENT,
    `tenant_id` BIGINT NOT NULL DEFAULT 1,
    `po_no` VARCHAR(40) NOT NULL,
    `supplier_id` BIGINT NOT NULL,
    `supplier_name` VARCHAR(128) NOT NULL,
    `sku_id` BIGINT NOT NULL,
    `sku_code` VARCHAR(64) NOT NULL,
    `qty` INT NOT NULL,
    `unit_cost_cny` DECIMAL(10,2) NOT NULL,
    `total_amount_cny` DECIMAL(12,2) NOT NULL,
    `po_status` VARCHAR(32) NOT NULL DEFAULT 'DRAFT' COMMENT 'DRAFT/APPROVED/RECEIVED/CANCELLED',
    `target_warehouse_code` VARCHAR(32) NOT NULL DEFAULT 'US_WEST',
    `creator` VARCHAR(64) NOT NULL,
    `remark` VARCHAR(255) DEFAULT '',
    `received_time` DATETIME DEFAULT NULL,
    `create_time` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    `update_time` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    UNIQUE KEY `uk_po_no` (`po_no`),
    KEY `idx_po_tenant_status` (`tenant_id`, `po_status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='国内供应链采购单';

-- 6. 头程国际物流发货单表（海运/空运备货至海外仓，一次性完成头程报关清关）
CREATE TABLE IF NOT EXISTS `scm_head_shipment` (
    `id` BIGINT PRIMARY KEY AUTO_INCREMENT,
    `tenant_id` BIGINT NOT NULL DEFAULT 1,
    `shipment_no` VARCHAR(40) NOT NULL,
    `target_warehouse_id` BIGINT NOT NULL,
    `target_warehouse_code` VARCHAR(32) NOT NULL,
    `transport_mode` VARCHAR(16) NOT NULL COMMENT 'SEA(美森海派)/AIR(空派专线)',
    `carrier_name` VARCHAR(64) NOT NULL,
    `hs_code` VARCHAR(32) NOT NULL DEFAULT '8504.40.99',
    `customs_status` VARCHAR(32) NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING/CLEARING/CLEARED',
    `shipment_status` VARCHAR(32) NOT NULL DEFAULT 'PACKING' COMMENT 'PACKING/CUSTOMS_CLEARANCE/IN_TRANSIT/RECEIVED',
    `box_count` INT NOT NULL DEFAULT 1,
    `box_length_cm` DECIMAL(8,2) NOT NULL DEFAULT 50.00,
    `box_width_cm` DECIMAL(8,2) NOT NULL DEFAULT 40.00,
    `box_height_cm` DECIMAL(8,2) NOT NULL DEFAULT 35.00,
    `actual_weight_kg` DECIMAL(10,2) NOT NULL,
    `volumetric_weight_kg` DECIMAL(10,2) NOT NULL COMMENT '体积重=L*W*H/6000*箱数',
    `chargeable_weight_kg` DECIMAL(10,2) NOT NULL COMMENT '计费重=max(实重,体积重)',
    `freight_rate_cny_kg` DECIMAL(10,2) NOT NULL,
    `total_freight_cny` DECIMAL(12,2) NOT NULL,
    `eta_days` INT NOT NULL DEFAULT 22,
    `creator` VARCHAR(64) NOT NULL,
    `received_time` DATETIME DEFAULT NULL,
    `create_time` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    `update_time` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    UNIQUE KEY `uk_head_shipment_no` (`shipment_no`),
    KEY `idx_head_tenant_status` (`tenant_id`, `shipment_status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='头程国际备货物流发货单';

CREATE TABLE IF NOT EXISTS `scm_head_shipment_item` (
    `id` BIGINT PRIMARY KEY AUTO_INCREMENT,
    `shipment_id` BIGINT NOT NULL,
    `shipment_no` VARCHAR(40) NOT NULL,
    `sku_id` BIGINT NOT NULL,
    `sku_code` VARCHAR(64) NOT NULL,
    `qty` INT NOT NULL,
    `allocated_freight_per_unit_cny` DECIMAL(10,2) NOT NULL DEFAULT 0.00,
    KEY `idx_head_item_ship` (`shipment_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='头程发货单SKU明细';

-- 7. 跨境售后退货与海外仓质检表 (RMA)
CREATE TABLE IF NOT EXISTS `oms_rma_order` (
    `id` BIGINT PRIMARY KEY AUTO_INCREMENT,
    `tenant_id` BIGINT NOT NULL DEFAULT 1,
    `rma_no` VARCHAR(40) NOT NULL,
    `order_no` VARCHAR(40) NOT NULL,
    `shop_id` BIGINT NOT NULL,
    `platform` VARCHAR(32) NOT NULL,
    `warehouse_id` BIGINT NOT NULL,
    `sku_id` BIGINT NOT NULL,
    `sku_code` VARCHAR(64) NOT NULL,
    `qty` INT NOT NULL DEFAULT 1,
    `rma_type` VARCHAR(32) NOT NULL DEFAULT 'RETURN_REFUND' COMMENT 'RETURN_REFUND/REFUND_ONLY/RESHIP',
    `reason` VARCHAR(255) NOT NULL,
    `rma_status` VARCHAR(32) NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING/RETURNING/QC_GOOD_RESTOCKED/QC_DEFECTIVE_SCRAPPED/REFUNDED/CLOSED',
    `qc_result` VARCHAR(32) DEFAULT 'WAIT_QC' COMMENT 'WAIT_QC/GOOD/DEFECTIVE',
    `refund_currency` VARCHAR(16) NOT NULL DEFAULT 'USD',
    `refund_orig_amount` DECIMAL(12,2) NOT NULL DEFAULT 0.00,
    `refund_cny_amount` DECIMAL(12,2) NOT NULL DEFAULT 0.00,
    `finance_synced` TINYINT NOT NULL DEFAULT 0,
    `deadline_utc` DATETIME DEFAULT NULL COMMENT 'Amazon 48小时自动退款截止倒计时',
    `operator` VARCHAR(64) NOT NULL,
    `create_time` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    `update_time` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    UNIQUE KEY `uk_rma_no` (`rma_no`),
    KEY `idx_rma_order` (`order_no`),
    KEY `idx_rma_shop_status` (`tenant_id`, `shop_id`, `rma_status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='跨境售后退货与海外仓质检单';

-- 8. 尾程物流轨迹节点表（按 tracking_no + node_code 幂等防重入库）
CREATE TABLE IF NOT EXISTS `oms_shipment_track` (
    `id` BIGINT PRIMARY KEY AUTO_INCREMENT,
    `tenant_id` BIGINT NOT NULL DEFAULT 1,
    `order_no` VARCHAR(40) NOT NULL,
    `tracking_no` VARCHAR(64) NOT NULL,
    `carrier_code` VARCHAR(32) NOT NULL,
    `node_code` VARCHAR(32) NOT NULL COMMENT 'LABEL_CREATED/PICKED_UP/IN_TRANSIT/OUT_FOR_DELIVERY/DELIVERED/EXCEPTION',
    `node_title` VARCHAR(128) NOT NULL,
    `location` VARCHAR(128) NOT NULL,
    `event_time_utc` DATETIME NOT NULL,
    `create_time` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE KEY `uk_track_node` (`tracking_no`, `node_code`),
    KEY `idx_track_order` (`order_no`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='尾程承运商物流轨迹幂等记录表';

-- 9. 企业级全局操作审计日志表 (AOP 自动记录)
CREATE TABLE IF NOT EXISTS `sys_audit_log` (
    `id` BIGINT PRIMARY KEY AUTO_INCREMENT,
    `tenant_id` BIGINT NOT NULL DEFAULT 1,
    `user_id` BIGINT DEFAULT NULL,
    `username` VARCHAR(64) NOT NULL,
    `role_code` VARCHAR(32) NOT NULL,
    `module` VARCHAR(32) NOT NULL,
    `action` VARCHAR(64) NOT NULL,
    `target_ref` VARCHAR(128) DEFAULT '',
    `status` VARCHAR(16) NOT NULL DEFAULT 'SUCCESS',
    `detail` VARCHAR(512) DEFAULT '',
    `duration_ms` BIGINT NOT NULL DEFAULT 0,
    `create_time` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    KEY `idx_audit_tenant_time` (`tenant_id`, `create_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='企业级全链路敏感操作审计日志';

-- =====================================================================
-- 注入 V2.0 企业级演示种子数据（幂等 INSERT IGNORE）
-- =====================================================================

-- 更新 SKU 基准日均销量与在途库存，制造清晰的分级补货预警演示效果
UPDATE `mdm_product_sku` SET `head_freight_cny` = 14.50, `avg_daily_sales` = 18.00 WHERE `sku_code` = 'SKU-A01';
UPDATE `mdm_product_sku` SET `head_freight_cny` = 14.50, `avg_daily_sales` = 14.50 WHERE `sku_code` = 'SKU-A02';
UPDATE `mdm_product_sku` SET `head_freight_cny` = 22.00, `avg_daily_sales` = 4.20  WHERE `sku_code` = 'SKU-B01';
UPDATE `mdm_product_sku` SET `head_freight_cny` = 16.00, `avg_daily_sales` = 2.00  WHERE `sku_code` = 'SKU-C01';

UPDATE `inv_overseas_stock` SET `in_transit_stock` = 200, `defective_stock` = 2 WHERE `warehouse_code` = 'US_WEST' AND `sku_code` = 'SKU-A01';
UPDATE `inv_overseas_stock` SET `in_transit_stock` = 0,   `defective_stock` = 0 WHERE `warehouse_code` = 'US_WEST' AND `sku_code` = 'SKU-A02';
UPDATE `inv_overseas_stock` SET `in_transit_stock` = 100, `defective_stock` = 1 WHERE `warehouse_code` = 'US_WEST' AND `sku_code` = 'SKU-B01';
UPDATE `inv_overseas_stock` SET `in_transit_stock` = 80,  `defective_stock` = 0 WHERE `warehouse_code` = 'SEA_SG'  AND `sku_code` = 'SKU-A01';

INSERT IGNORE INTO `scm_supplier` (`id`, `tenant_id`, `supplier_code`, `supplier_name`, `contact_name`, `contact_phone`, `city`, `lead_time_days`, `payment_terms`, `rating`) VALUES
(1, 1, 'SUP-SZ-3C',  '深圳市智联创新电子厂（3C无线充源头厂）', '林厂长', '138-0013-8801', '深圳宝安', 7,  '30%定金+验货结清', 4.9),
(2, 1, 'SUP-NB-SPT', '宁波健步环保运动用品有限公司',          '周经理', '139-0021-7762', '浙江宁波', 10, '月结30天',        4.7),
(3, 1, 'SUP-DG-PET', '东莞宠趣智能硬件制造厂',                '陈总',   '137-6620-3390', '广东东莞', 9,  '现款现货',        4.8);

INSERT IGNORE INTO `scm_purchase_order` (`id`, `tenant_id`, `po_no`, `supplier_id`, `supplier_name`, `sku_id`, `sku_code`, `qty`, `unit_cost_cny`, `total_amount_cny`, `po_status`, `target_warehouse_code`, `creator`, `remark`, `received_time`) VALUES
(1, 1, 'PO20261215001', 1, '深圳市智联创新电子厂（3C无线充源头厂）', 2001, 'SKU-A01', 300, 66.50, 19950.00, 'RECEIVED', 'US_WEST', 'admin',  '美西圣诞大促常规备货', NOW() - INTERVAL 6 DAY),
(2, 1, 'PO20261221002', 1, '深圳市智联创新电子厂（3C无线充源头厂）', 2002, 'SKU-A02', 250, 69.00, 17250.00, 'APPROVED', 'US_WEST', 'ops_us', 'SKU-A02 断货预警紧急采购', NULL),
(3, 1, 'PO20261222003', 3, '东莞宠趣智能硬件制造厂',                2004, 'SKU-C01', 120, 83.00,  9960.00, 'DRAFT',    'SEA_SG',  'admin',  '新加坡元旦补货草稿', NULL);

INSERT IGNORE INTO `scm_head_shipment` (`id`, `tenant_id`, `shipment_no`, `target_warehouse_id`, `target_warehouse_code`, `transport_mode`, `carrier_name`, `hs_code`, `customs_status`, `shipment_status`, `box_count`, `box_length_cm`, `box_width_cm`, `box_height_cm`, `actual_weight_kg`, `volumetric_weight_kg`, `chargeable_weight_kg`, `freight_rate_cny_kg`, `total_freight_cny`, `eta_days`, `creator`) VALUES
(1, 1, 'HMS20261218001', 301, 'US_WEST', 'SEA', '美森快船正班 CLX', '8504.40.99', 'CLEARED',  'IN_TRANSIT',        10, 52.00, 42.00, 36.00, 118.00, 131.04, 131.04, 13.50, 1769.04, 18, 'admin'),
(2, 1, 'HMS20261222002', 302, 'SEA_SG',  'AIR', '顺丰国际空派专线', '8504.40.99', 'CLEARING', 'CUSTOMS_CLEARANCE',  4, 48.00, 38.00, 32.00,  34.00,  38.91,  38.91, 28.00, 1089.48,  5, 'admin');

INSERT IGNORE INTO `scm_head_shipment_item` (`id`, `shipment_id`, `shipment_no`, `sku_id`, `sku_code`, `qty`, `allocated_freight_per_unit_cny`) VALUES
(1, 1, 'HMS20261218001', 2001, 'SKU-A01', 200,  8.85),
(2, 2, 'HMS20261222002', 2001, 'SKU-A01',  80, 13.62);

INSERT IGNORE INTO `oms_rma_order` (`id`, `tenant_id`, `rma_no`, `order_no`, `shop_id`, `platform`, `warehouse_id`, `sku_id`, `sku_code`, `qty`, `rma_type`, `reason`, `rma_status`, `qc_result`, `refund_currency`, `refund_orig_amount`, `refund_cny_amount`, `finance_synced`, `deadline_utc`, `operator`) VALUES
(1, 1, 'RMA20261222001', 'YM202612200001', 101, 'AMAZON', 301, 2001, 'SKU-A01', 1, 'RETURN_REFUND', '买家反馈手机壳过厚导致磁吸力度不及预期，申请退货回美西海外仓', 'RETURNING', 'WAIT_QC', 'USD', 34.99, 251.93, 0, DATE_ADD(UTC_TIMESTAMP(), INTERVAL 19 HOUR), 'ops_us'),
(2, 1, 'RMA20261222002', 'YM202612220003', 103, 'SHOPEE', 302, 2001, 'SKU-A01', 1, 'RETURN_REFUND', '外包装运输压损，新加坡樟宜仓收货待质检判定良品/残次',       'PENDING',   'WAIT_QC', 'SGD', 48.00, 256.80, 0, DATE_ADD(UTC_TIMESTAMP(), INTERVAL 36 HOUR), 'ops_sea');

INSERT IGNORE INTO `oms_shipment_track` (`tenant_id`, `order_no`, `tracking_no`, `carrier_code`, `node_code`, `node_title`, `location`, `event_time_utc`) VALUES
(1, 'YM202612200001', '9400111899223344556677', 'USPS', 'LABEL_CREATED', '美西海外仓已打印尾程面单并交接 USPS',       'City of Industry, CA, USA', UTC_TIMESTAMP() - INTERVAL 34 HOUR),
(1, 'YM202612200001', '9400111899223344556677', 'USPS', 'PICKED_UP',     'USPS 洛杉矶分拨中心已揽收扫描 (RTS 达标)', 'Los Angeles Distribution Center, CA', UTC_TIMESTAMP() - INTERVAL 28 HOUR),
(1, 'YM202612200001', '9400111899223344556677', 'USPS', 'IN_TRANSIT',    '快件离开洛杉矶分拨中心，发往目的地邮局',    'Downtown Los Angeles, CA 90015', UTC_TIMESTAMP() - INTERVAL 10 HOUR),
(1, 'YM202612220003', 'NVSG2026122200912',      'NINJAVAN', 'LABEL_CREATED', '新加坡樟宜仓已完成分拣贴标',            'Changi Logistics Hub, SG', UTC_TIMESTAMP() - INTERVAL 16 HOUR),
(1, 'YM202612220003', 'NVSG2026122200912',      'NINJAVAN', 'PICKED_UP',     'NinjaVan 新加坡干线仓已揽收',           'Yio Chu Kang Hub, SG', UTC_TIMESTAMP() - INTERVAL 9 HOUR);

INSERT IGNORE INTO `sys_audit_log` (`tenant_id`, `user_id`, `username`, `role_code`, `module`, `action`, `target_ref`, `status`, `detail`, `duration_ms`) VALUES
(1, 1, 'admin',  'ADMIN', 'SCM', 'RECEIVE_PO',      'PO20261215001',  'SUCCESS', '采购入库300件SKU-A01，更新移动加权采购成本', 38),
(1, 1, 'admin',  'ADMIN', 'OMS', 'PUSH_TO_WMS',     'YM202612200001', 'SUCCESS', '推单美西仓并成功回传USPS尾程运单号',         112),
(1, 2, 'ops_us', 'OPS',   'AI',  'CROSS_SHOP_DENY', 'shopId=103',     'DENIED',  '美区运营尝试通过AI查询新加坡店103毛利被拦截', 9);
