-- =====================================================================
-- 优脉云轻量级跨境电商 ERP - 核心数据库建表规范 (MySQL 8.0)
-- 规范要求：微服务分域命名、不建物理外键、靠逻辑外键 + 唯一索引 + 状态机 + MQ 补偿保一致
-- =====================================================================

CREATE DATABASE IF NOT EXISTS `youmai_crossborder_erp`
    DEFAULT CHARACTER SET utf8mb4
    DEFAULT COLLATE utf8mb4_unicode_ci;

USE `youmai_crossborder_erp`;

-- ---------------------------------------------------------------------
-- 0. 多租户与权限基础域 (轻量复用芋道 RBAC / Tenant 模型)
-- ---------------------------------------------------------------------
DROP TABLE IF EXISTS `sys_tenant`;
CREATE TABLE `sys_tenant` (
    `id`           BIGINT       NOT NULL AUTO_INCREMENT COMMENT '租户ID',
    `tenant_name`  VARCHAR(100) NOT NULL COMMENT '商户名称',
    `contact_name` VARCHAR(64)  DEFAULT '' COMMENT '联系人',
    `status`       TINYINT      NOT NULL DEFAULT 1 COMMENT '状态: 1正常 0停用',
    `create_time`  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    `update_time`  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    `deleted`      TINYINT      NOT NULL DEFAULT 0,
    PRIMARY KEY (`id`)
) ENGINE=InnoDB COMMENT='小微跨境商户租户表';

DROP TABLE IF EXISTS `sys_user`;
CREATE TABLE `sys_user` (
    `id`                  BIGINT       NOT NULL AUTO_INCREMENT COMMENT '用户ID',
    `tenant_id`           BIGINT       NOT NULL COMMENT '所属租户ID',
    `username`            VARCHAR(64)  NOT NULL COMMENT '登录账号',
    `password_hash`       VARCHAR(128) NOT NULL COMMENT '密码摘要',
    `nickname`            VARCHAR(64)  NOT NULL COMMENT '姓名',
    `role_code`           VARCHAR(32)  NOT NULL COMMENT '角色: ADMIN/OPS/CS',
    `authorized_shop_ids` VARCHAR(255) DEFAULT '' COMMENT '授权店铺ID逗号分隔(ADMIN为ALL)',
    `status`              TINYINT      NOT NULL DEFAULT 1,
    `create_time`         DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    `update_time`         DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    `deleted`             TINYINT      NOT NULL DEFAULT 0,
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_username` (`username`),
    KEY `idx_tenant` (`tenant_id`)
) ENGINE=InnoDB COMMENT='系统用户与店铺数据权限表';

-- ---------------------------------------------------------------------
-- 1. 店铺渠道域 (channel)
-- ---------------------------------------------------------------------
DROP TABLE IF EXISTS `ch_shop_auth`;
CREATE TABLE `ch_shop_auth` (
    `id`               BIGINT       NOT NULL AUTO_INCREMENT COMMENT '店铺ID',
    `tenant_id`        BIGINT       NOT NULL COMMENT '租户ID',
    `shop_name`        VARCHAR(100) NOT NULL COMMENT '店铺名称',
    `platform`         VARCHAR(32)  NOT NULL COMMENT '平台: AMAZON/TIKTOK/SHOPEE',
    `site`             VARCHAR(16)  NOT NULL COMMENT '站点: US/UK/DE/SG/MY',
    `seller_id`        VARCHAR(64)  NOT NULL COMMENT '平台卖家ID',
    `currency`         VARCHAR(8)   NOT NULL DEFAULT 'USD' COMMENT '默认币种',
    `access_token`     VARCHAR(255) NOT NULL COMMENT 'OAuth access_token',
    `refresh_token`    VARCHAR(255) NOT NULL COMMENT 'OAuth refresh_token',
    `token_expire_at`  DATETIME     NOT NULL COMMENT 'Token到期时间(UTC)',
    `webhook_secret`   VARCHAR(128) NOT NULL COMMENT 'Webhook验签密钥',
    `auth_status`      VARCHAR(32)  NOT NULL DEFAULT 'NORMAL' COMMENT 'NORMAL/EXPIRED_ALERT/REVOKED',
    `last_sync_at`     DATETIME     DEFAULT NULL COMMENT '最近增量拉单时间',
    `create_time`      DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    `update_time`      DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    `deleted`          TINYINT      NOT NULL DEFAULT 0,
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_tenant_plat_seller` (`tenant_id`, `platform`, `seller_id`),
    KEY `idx_expire` (`auth_status`, `token_expire_at`)
) ENGINE=InnoDB COMMENT='多平台店铺与OAuth Token托管表';

-- ---------------------------------------------------------------------
-- 2. 商品与海外仓库存域 (mdm / inventory)
-- ---------------------------------------------------------------------
DROP TABLE IF EXISTS `mdm_product_spu`;
CREATE TABLE `mdm_product_spu` (
    `id`            BIGINT       NOT NULL AUTO_INCREMENT COMMENT 'SPU ID',
    `tenant_id`     BIGINT       NOT NULL COMMENT '租户ID',
    `spu_code`      VARCHAR(64)  NOT NULL COMMENT 'SPU编码',
    `name_cn`       VARCHAR(128) NOT NULL COMMENT '中文品名',
    `name_en`       VARCHAR(200) NOT NULL COMMENT '英文品名',
    `category`      VARCHAR(64)  NOT NULL COMMENT '类目',
    `cert_file_url` VARCHAR(255) DEFAULT '' COMMENT '资质文件URL(MinIO)',
    `status`        TINYINT      NOT NULL DEFAULT 1 COMMENT '1启用 0停用',
    `create_time`   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    `update_time`   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    `deleted`       TINYINT      NOT NULL DEFAULT 0,
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_tenant_spu` (`tenant_id`, `spu_code`)
) ENGINE=InnoDB COMMENT='跨境商品SPU主数据表';

DROP TABLE IF EXISTS `mdm_product_sku`;
CREATE TABLE `mdm_product_sku` (
    `id`                BIGINT        NOT NULL AUTO_INCREMENT COMMENT 'SKU ID',
    `tenant_id`         BIGINT        NOT NULL COMMENT '租户ID',
    `spu_id`            BIGINT        NOT NULL COMMENT '逻辑外键: SPU ID',
    `sku_code`          VARCHAR(64)   NOT NULL COMMENT 'SKU编码',
    `spec_name`         VARCHAR(128)  NOT NULL COMMENT '规格描述',
    `weight_g`          INT           NOT NULL DEFAULT 500 COMMENT '单件重量(克)',
    `purchase_cost_cny` DECIMAL(12,2) NOT NULL DEFAULT 0.00 COMMENT '采购成本(CNY)',
    `sale_price_usd`    DECIMAL(12,2) NOT NULL DEFAULT 0.00 COMMENT '参考售价(USD)',
    `status`            TINYINT       NOT NULL DEFAULT 1,
    `create_time`       DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    `update_time`       DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    `deleted`           TINYINT       NOT NULL DEFAULT 0,
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_tenant_sku` (`tenant_id`, `sku_code`),
    KEY `idx_spu` (`spu_id`)
) ENGINE=InnoDB COMMENT='跨境商品SKU主数据表';

DROP TABLE IF EXISTS `inv_warehouse`;
CREATE TABLE `inv_warehouse` (
    `id`             BIGINT       NOT NULL AUTO_INCREMENT COMMENT '海外仓ID',
    `tenant_id`      BIGINT       NOT NULL COMMENT '租户ID',
    `warehouse_code` VARCHAR(32)  NOT NULL COMMENT '仓库编码',
    `warehouse_name` VARCHAR(100) NOT NULL COMMENT '仓库名称',
    `country_code`   VARCHAR(16)  NOT NULL COMMENT '所在国家: US/SG/DE',
    `api_base_url`   VARCHAR(255) NOT NULL COMMENT '海外仓HTTP API地址',
    `status`         TINYINT      NOT NULL DEFAULT 1,
    `create_time`    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    `update_time`    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    `deleted`        TINYINT      NOT NULL DEFAULT 0,
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_tenant_wh` (`tenant_id`, `warehouse_code`)
) ENGINE=InnoDB COMMENT='第三方海外仓配置表';

DROP TABLE IF EXISTS `inv_overseas_stock`;
CREATE TABLE `inv_overseas_stock` (
    `id`                  BIGINT      NOT NULL AUTO_INCREMENT COMMENT '库存ID',
    `tenant_id`           BIGINT      NOT NULL COMMENT '租户ID',
    `warehouse_id`        BIGINT      NOT NULL COMMENT '海外仓ID',
    `warehouse_code`      VARCHAR(32) NOT NULL COMMENT '海外仓编码',
    `sku_id`              BIGINT      NOT NULL COMMENT 'SKU ID',
    `sku_code`            VARCHAR(64) NOT NULL COMMENT 'SKU编码',
    `physical_stock`      INT         NOT NULL DEFAULT 0 COMMENT '海外仓实物镜像库存',
    `locked_stock`        INT         NOT NULL DEFAULT 0 COMMENT '订单预占库存',
    `available_stock`     INT         NOT NULL DEFAULT 0 COMMENT '当前可用库存',
    `reconcile_diff`      INT         NOT NULL DEFAULT 0 COMMENT '最近一次对账差异',
    `last_reconcile_time` DATETIME    DEFAULT NULL COMMENT '最近对账时间',
    `create_time`         DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    `update_time`         DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_wh_sku` (`warehouse_id`, `sku_id`),
    KEY `idx_tenant_sku` (`tenant_id`, `sku_code`)
) ENGINE=InnoDB COMMENT='海外仓SKU共享库存镜像表';

DROP TABLE IF EXISTS `inv_stock_flow`;
CREATE TABLE `inv_stock_flow` (
    `id`              BIGINT      NOT NULL AUTO_INCREMENT COMMENT '流水ID',
    `tenant_id`       BIGINT      NOT NULL COMMENT '租户ID',
    `flow_no`         VARCHAR(64) NOT NULL COMMENT '流水号',
    `order_no`        VARCHAR(64) NOT NULL COMMENT '关联单号(或对账批次号)',
    `warehouse_id`    BIGINT      NOT NULL COMMENT '海外仓ID',
    `sku_id`          BIGINT      NOT NULL COMMENT 'SKU ID',
    `sku_code`        VARCHAR(64) NOT NULL COMMENT 'SKU编码',
    `biz_type`        VARCHAR(32) NOT NULL COMMENT 'LOCK/DEDUCT/RELEASE/RECONCILE',
    `change_qty`      INT         NOT NULL COMMENT '变动数量',
    `after_available` INT         NOT NULL COMMENT '变动后可用库存',
    `after_locked`    INT         NOT NULL COMMENT '变动后预占库存',
    `remark`          VARCHAR(255) DEFAULT '',
    `create_time`     DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_order_sku_biz` (`order_no`, `sku_id`, `biz_type`),
    KEY `idx_wh_sku_time` (`warehouse_id`, `sku_id`, `create_time`)
) ENGINE=InnoDB COMMENT='海外仓库存变动流水表(幂等防重)';

-- ---------------------------------------------------------------------
-- 3. 订单状态机与履约域 (oms)
-- ---------------------------------------------------------------------
DROP TABLE IF EXISTS `oms_order_main`;
CREATE TABLE `oms_order_main` (
    `id`                BIGINT        NOT NULL AUTO_INCREMENT COMMENT '订单ID',
    `tenant_id`         BIGINT        NOT NULL COMMENT '租户ID',
    `order_no`          VARCHAR(64)   NOT NULL COMMENT 'ERP标准订单号',
    `shop_id`           BIGINT        NOT NULL COMMENT '所属店铺ID',
    `platform`          VARCHAR(32)   NOT NULL COMMENT '平台: AMAZON/TIKTOK/SHOPEE',
    `site`              VARCHAR(16)   NOT NULL COMMENT '站点: US/SG/DE',
    `platform_order_id` VARCHAR(64)   NOT NULL COMMENT '外部平台订单号',
    `order_status`      VARCHAR(32)   NOT NULL COMMENT 'WAIT_PAY/WAIT_ALLOCATE/MANUAL_HOLD/PUSHED_WMS/SHIPPED/COMPLETED/CANCELLED/AFTER_SALE',
    `buyer_name`        VARCHAR(100)  NOT NULL COMMENT '买家姓名',
    `country_code`      VARCHAR(16)   NOT NULL COMMENT '收货目的国: US/SG/DE',
    `address_detail`    VARCHAR(255)  NOT NULL COMMENT '收货地址',
    `currency`          VARCHAR(8)    NOT NULL DEFAULT 'USD' COMMENT '原币种',
    `total_amount`      DECIMAL(12,2) NOT NULL DEFAULT 0.00 COMMENT '订单总金额(原币种)',
    `total_weight_g`    INT           NOT NULL DEFAULT 0 COMMENT '总重量(克)',
    `warehouse_id`      BIGINT        DEFAULT NULL COMMENT '分配的海外仓ID',
    `hold_reason`       VARCHAR(255)  DEFAULT '' COMMENT '人工审单挂起原因',
    `pay_time_utc`      DATETIME      DEFAULT NULL COMMENT '支付时间(UTC)',
    `create_time`       DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    `update_time`       DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_order_no` (`order_no`),
    UNIQUE KEY `uk_plat_order` (`platform`, `platform_order_id`),
    KEY `idx_shop_status_ctime` (`shop_id`, `order_status`, `create_time`),
    KEY `idx_tenant_ctime` (`tenant_id`, `create_time`)
) ENGINE=InnoDB COMMENT='跨境标准订单主表';

DROP TABLE IF EXISTS `oms_order_item`;
CREATE TABLE `oms_order_item` (
    `id`          BIGINT        NOT NULL AUTO_INCREMENT,
    `tenant_id`   BIGINT        NOT NULL,
    `order_id`    BIGINT        NOT NULL,
    `order_no`    VARCHAR(64)   NOT NULL,
    `sku_id`      BIGINT        NOT NULL,
    `sku_code`    VARCHAR(64)   NOT NULL,
    `qty`         INT           NOT NULL,
    `unit_price`  DECIMAL(12,2) NOT NULL,
    `sub_total`   DECIMAL(12,2) NOT NULL,
    `create_time` DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    KEY `idx_order_no` (`order_no`)
) ENGINE=InnoDB COMMENT='跨境订单明细表';

DROP TABLE IF EXISTS `oms_order_status_log`;
CREATE TABLE `oms_order_status_log` (
    `id`          BIGINT       NOT NULL AUTO_INCREMENT,
    `tenant_id`   BIGINT       NOT NULL,
    `order_no`    VARCHAR(64)  NOT NULL,
    `from_status` VARCHAR(32)  NOT NULL,
    `to_status`   VARCHAR(32)  NOT NULL,
    `event_type`  VARCHAR(32)  NOT NULL,
    `operator`    VARCHAR(64)  NOT NULL,
    `remark`      VARCHAR(255) DEFAULT '',
    `create_time` DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    KEY `idx_order_no` (`order_no`, `create_time`)
) ENGINE=InnoDB COMMENT='订单状态机变更审计日志表';

DROP TABLE IF EXISTS `oms_warehouse_rule`;
CREATE TABLE `oms_warehouse_rule` (
    `id`                    BIGINT      NOT NULL AUTO_INCREMENT,
    `tenant_id`             BIGINT      NOT NULL,
    `rule_name`             VARCHAR(100) NOT NULL,
    `country_code`          VARCHAR(16) NOT NULL COMMENT '目的国代码',
    `priority_warehouse_id` BIGINT      NOT NULL COMMENT '首选海外仓ID',
    `backup_warehouse_id`   BIGINT      DEFAULT NULL COMMENT '备用海外仓ID',
    `max_weight_g`          INT         NOT NULL DEFAULT 20000 COMMENT '单包裹最大重量(克)',
    `priority_no`           INT         NOT NULL DEFAULT 1,
    `enabled`               TINYINT     NOT NULL DEFAULT 1,
    `create_time`           DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    KEY `idx_tenant_country` (`tenant_id`, `country_code`, `enabled`)
) ENGINE=InnoDB COMMENT='轻量化海外仓分仓规则表';

DROP TABLE IF EXISTS `oms_shipment_info`;
CREATE TABLE `oms_shipment_info` (
    `id`                       BIGINT      NOT NULL AUTO_INCREMENT,
    `tenant_id`                BIGINT      NOT NULL,
    `order_no`                 VARCHAR(64) NOT NULL,
    `warehouse_id`             BIGINT      NOT NULL,
    `wms_outbound_no`          VARCHAR(64) NOT NULL COMMENT '海外仓出库单号',
    `carrier_code`             VARCHAR(32) NOT NULL COMMENT '尾程承运商: USPS/UPS/NINJAVAN',
    `tracking_no`              VARCHAR(64) DEFAULT '' COMMENT '尾程运单号',
    `deliver_status`           VARCHAR(32) NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING/IN_TRANSIT/DELIVERED/OVERDUE_ALERT',
    `platform_callback_status` VARCHAR(32) NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING/SUCCESS/FAILED',
    `ship_time_utc`            DATETIME    DEFAULT NULL,
    `deliver_time_utc`         DATETIME    DEFAULT NULL,
    `create_time`              DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    `update_time`              DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_order_no` (`order_no`),
    KEY `idx_tracking` (`tracking_no`),
    KEY `idx_overdue` (`deliver_status`, `ship_time_utc`)
) ENGINE=InnoDB COMMENT='海外仓发货与物流运单状态表';

-- ---------------------------------------------------------------------
-- 4. 轻量级财务对账与毛利域 (fms)
-- ---------------------------------------------------------------------
DROP TABLE IF EXISTS `fms_currency_rate`;
CREATE TABLE `fms_currency_rate` (
    `currency`    VARCHAR(8)    NOT NULL COMMENT '币种代码',
    `rate_to_cny` DECIMAL(10,4) NOT NULL COMMENT '兑人民币参考汇率',
    `update_time` DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (`currency`)
) ENGINE=InnoDB COMMENT='多币种参考汇率表';

DROP TABLE IF EXISTS `fms_fee_detail`;
CREATE TABLE `fms_fee_detail` (
    `id`            BIGINT        NOT NULL AUTO_INCREMENT,
    `tenant_id`     BIGINT        NOT NULL,
    `order_no`      VARCHAR(64)   NOT NULL,
    `shop_id`       BIGINT        NOT NULL,
    `fee_type`      VARCHAR(32)   NOT NULL COMMENT 'PAYOUT/COMMISSION/PAYMENT_FEE/WMS_OP/WMS_FREIGHT',
    `orig_currency` VARCHAR(8)    NOT NULL,
    `orig_amount`   DECIMAL(12,2) NOT NULL,
    `exchange_rate` DECIMAL(10,4) NOT NULL,
    `cny_amount`    DECIMAL(12,2) NOT NULL,
    `bill_date`     DATE          NOT NULL,
    `source_ref_no` VARCHAR(64)   DEFAULT '' COMMENT '外部账单流水号',
    `create_time`   DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_order_feetype` (`order_no`, `fee_type`),
    KEY `idx_shop_date` (`shop_id`, `bill_date`)
) ENGINE=InnoDB COMMENT='平台佣金与海外仓费用明细表(唯一键防重)';

DROP TABLE IF EXISTS `fms_order_profit`;
CREATE TABLE `fms_order_profit` (
    `id`               BIGINT        NOT NULL AUTO_INCREMENT,
    `tenant_id`        BIGINT        NOT NULL,
    `order_no`         VARCHAR(64)   NOT NULL,
    `shop_id`          BIGINT        NOT NULL,
    `platform`         VARCHAR(32)   NOT NULL,
    `revenue_cny`      DECIMAL(12,2) NOT NULL DEFAULT 0.00 COMMENT '实收货款(CNY)',
    `purchase_cost_cny` DECIMAL(12,2) NOT NULL DEFAULT 0.00 COMMENT '采购成本(CNY)',
    `platform_fee_cny` DECIMAL(12,2) NOT NULL DEFAULT 0.00 COMMENT '平台佣金+手续费(CNY)',
    `wms_fee_cny`      DECIMAL(12,2) NOT NULL DEFAULT 0.00 COMMENT '海外仓操作+运费(CNY)',
    `gross_profit_cny` DECIMAL(12,2) NOT NULL DEFAULT 0.00 COMMENT '单笔毛利(CNY)',
    `profit_rate`      DECIMAL(6,2)  NOT NULL DEFAULT 0.00 COMMENT '毛利率(%)',
    `reconcile_status` VARCHAR(32)   NOT NULL DEFAULT 'NORMAL' COMMENT 'NORMAL/DIFF_RED',
    `diff_remark`      VARCHAR(255)  DEFAULT '',
    `update_time`      DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_order_no` (`order_no`),
    KEY `idx_shop_status` (`shop_id`, `reconcile_status`)
) ENGINE=InnoDB COMMENT='订单毛利核算与异常差异表';

-- ---------------------------------------------------------------------
-- 5. AI 跨境业务智能助手域 (ai)
-- ---------------------------------------------------------------------
DROP TABLE IF EXISTS `ai_kb_document`;
CREATE TABLE `ai_kb_document` (
    `id`          BIGINT       NOT NULL AUTO_INCREMENT,
    `tenant_id`   BIGINT       NOT NULL,
    `doc_code`    VARCHAR(64)  NOT NULL COMMENT '文档逻辑编码(更新版本时按此置旧版本失效)',
    `title`       VARCHAR(200) NOT NULL COMMENT '文档标题',
    `doc_type`    VARCHAR(32)  NOT NULL COMMENT 'POLICY/CUSTOMS_VAT/WMS_SOP/AFTER_SALE',
    `platform`    VARCHAR(32)  NOT NULL DEFAULT 'ALL' COMMENT 'ALL/AMAZON/TIKTOK/SHOPEE',
    `site`        VARCHAR(16)  NOT NULL DEFAULT 'ALL' COMMENT 'ALL/US/EU/SG',
    `version`     VARCHAR(16)  NOT NULL DEFAULT 'v1',
    `is_active`   TINYINT      NOT NULL DEFAULT 1 COMMENT '1生效 0已失效(防旧条款串味)',
    `file_url`    VARCHAR(255) DEFAULT '' COMMENT '原件路径(MinIO或本地)',
    `content`     LONGTEXT     NOT NULL COMMENT '文档正文',
    `chunk_count` INT          NOT NULL DEFAULT 0,
    `create_time` DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    `update_time` DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    KEY `idx_filter` (`tenant_id`, `platform`, `site`, `is_active`),
    KEY `idx_doc_code` (`tenant_id`, `doc_code`)
) ENGINE=InnoDB COMMENT='跨境知识库文档表';

DROP TABLE IF EXISTS `ai_kb_chunk`;
CREATE TABLE `ai_kb_chunk` (
    `id`          BIGINT       NOT NULL AUTO_INCREMENT,
    `tenant_id`   BIGINT       NOT NULL,
    `doc_id`      BIGINT       NOT NULL,
    `doc_title`   VARCHAR(200) NOT NULL,
    `chunk_no`    INT          NOT NULL,
    `content`     TEXT         NOT NULL,
    `vector_json` LONGTEXT     DEFAULT NULL COMMENT '本地模式缓存Embedding向量(cloud模式存Milvus)',
    `platform`    VARCHAR(32)  NOT NULL DEFAULT 'ALL',
    `site`        VARCHAR(16)  NOT NULL DEFAULT 'ALL',
    `is_active`   TINYINT      NOT NULL DEFAULT 1,
    `create_time` DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    KEY `idx_doc_id` (`doc_id`),
    KEY `idx_active_filter` (`tenant_id`, `platform`, `site`, `is_active`)
) ENGINE=InnoDB COMMENT='跨境知识库切片表';

DROP TABLE IF EXISTS `ai_chat_session`;
CREATE TABLE `ai_chat_session` (
    `id`          VARCHAR(64)  NOT NULL COMMENT '会话ID',
    `tenant_id`   BIGINT       NOT NULL,
    `user_id`     BIGINT       NOT NULL,
    `title`       VARCHAR(128) NOT NULL DEFAULT '新对话',
    `platform`    VARCHAR(32)  DEFAULT 'ALL',
    `site`        VARCHAR(16)  DEFAULT 'ALL',
    `create_time` DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    `update_time` DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    KEY `idx_user` (`tenant_id`, `user_id`, `update_time`)
) ENGINE=InnoDB COMMENT='AI会话表';

DROP TABLE IF EXISTS `ai_chat_message`;
CREATE TABLE `ai_chat_message` (
    `id`             BIGINT       NOT NULL AUTO_INCREMENT,
    `session_id`     VARCHAR(64)  NOT NULL,
    `role`           VARCHAR(16)  NOT NULL COMMENT 'USER/ASSISTANT/TOOL',
    `content`        LONGTEXT     NOT NULL,
    `citations_json` TEXT         DEFAULT NULL COMMENT '引用来源JSON',
    `create_time`    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    KEY `idx_session` (`session_id`, `create_time`)
) ENGINE=InnoDB COMMENT='AI多轮消息历史表';

DROP TABLE IF EXISTS `ai_tool_call_log`;
CREATE TABLE `ai_tool_call_log` (
    `id`               BIGINT       NOT NULL AUTO_INCREMENT,
    `tenant_id`        BIGINT       NOT NULL,
    `user_id`          BIGINT       NOT NULL,
    `session_id`       VARCHAR(64)  DEFAULT '',
    `tool_name`        VARCHAR(64)  NOT NULL,
    `masked_args`      VARCHAR(512) DEFAULT '',
    `result_code`      VARCHAR(32)  NOT NULL COMMENT 'OK/DENIED_UNAUTHORIZED/TIMEOUT_FALLBACK/ERROR',
    `duration_ms`      BIGINT       NOT NULL DEFAULT 0,
    `create_time`      DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    KEY `idx_tenant_time` (`tenant_id`, `create_time`)
) ENGINE=InnoDB COMMENT='AI Tool Calling 安全审计日志表';
