USE `youmai_crossborder_erp`;

-- 1. 租户与用户（密码均为 123456，演示环境 SHA-256 摘要）
INSERT INTO `sys_tenant` (`id`, `tenant_name`, `contact_name`, `status`) VALUES
(1, '星海优品跨境商贸（试点商户A）', '王总', 1),
(2, '蓝鲸家居出海（试点商户B）', '李总', 1);

INSERT INTO `sys_user` (`id`, `tenant_id`, `username`, `password_hash`, `nickname`, `role_code`, `authorized_shop_ids`, `status`) VALUES
(1, 1, 'admin',   '8d969eef6ecad3c29a3a629280e686cf0c3f5d5a86aff3ca12020c923adc6c92', '王老板(全店管理员)', 'ADMIN', 'ALL', 1),
(2, 1, 'ops_us',  '8d969eef6ecad3c29a3a629280e686cf0c3f5d5a86aff3ca12020c923adc6c92', '张运营(仅美区店铺)', 'OPS',   '101,102', 1),
(3, 1, 'ops_sea', '8d969eef6ecad3c29a3a629280e686cf0c3f5d5a86aff3ca12020c923adc6c92', '陈客服(仅新加坡站)', 'CS',    '103', 1);

-- 2. 多平台店铺授权（Amazon US / TikTok Shop US / Shopee SG）
INSERT INTO `ch_shop_auth` (`id`, `tenant_id`, `shop_name`, `platform`, `site`, `seller_id`, `currency`, `access_token`, `refresh_token`, `token_expire_at`, `webhook_secret`, `auth_status`, `last_sync_at`) VALUES
(101, 1, 'StarSea Amazon US',     'AMAZON', 'US', 'AMZ-SELLER-US-01', 'USD', 'amz_atk_demo_valid_101', 'amz_rtk_demo_101', DATE_ADD(UTC_TIMESTAMP(), INTERVAL 6 HOUR), 'whsec_amazon_101', 'NORMAL', NOW()),
(102, 1, 'StarSea TikTok US',     'TIKTOK', 'US', 'TT-SELLER-US-02',  'USD', 'tt_atk_demo_expiring_102', 'tt_rtk_demo_102', DATE_ADD(UTC_TIMESTAMP(), INTERVAL 10 MINUTE), 'whsec_tiktok_102', 'NORMAL', NOW()),
(103, 1, 'StarSea Shopee SG',     'SHOPEE', 'SG', 'SHP-SELLER-SG-03', 'SGD', 'shp_atk_demo_valid_103', 'shp_rtk_demo_103', DATE_ADD(UTC_TIMESTAMP(), INTERVAL 12 HOUR), 'whsec_shopee_103', 'NORMAL', NOW());

-- 3. 跨境商品 SPU & SKU
INSERT INTO `mdm_product_spu` (`id`, `tenant_id`, `spu_code`, `name_cn`, `name_en`, `category`, `cert_file_url`, `status`) VALUES
(1001, 1, 'SPU-MAG-CHG', '磁吸无线快充支架', 'MagSafe 3-in-1 Wireless Charger Stand', '3C数码', '/minio/certs/fcc_spu_mag_chg.pdf', 1),
(1002, 1, 'SPU-YOGA-MAT', '防滑TPE环保瑜伽垫', 'Eco Non-Slip TPE Yoga Mat 6mm', '运动户外', '/minio/certs/reach_yoga_mat.pdf', 1),
(1003, 1, 'SPU-PET-FNT', '智能静音宠物饮水机', 'Smart Ultra-Quiet Pet Water Fountain', '宠物用品', '/minio/certs/ul_pet_fnt.pdf', 1);

INSERT INTO `mdm_product_sku` (`id`, `tenant_id`, `spu_id`, `sku_code`, `spec_name`, `weight_g`, `purchase_cost_cny`, `sale_price_usd`, `status`) VALUES
(2001, 1, 1001, 'SKU-A01', '曜石黑 / 美规插头', 380,  68.00, 34.99, 1),
(2002, 1, 1001, 'SKU-A02', '星光白 / 美规插头', 380,  70.00, 35.99, 1),
(2003, 1, 1002, 'SKU-B01', '雾霾蓝 / 6mm 加宽', 950,  42.00, 26.99, 1),
(2004, 1, 1003, 'SKU-C01', '陶瓷白 / 2.5L 升级款', 1200, 85.00, 44.99, 1);

-- 4. 第三方海外仓 & 库存镜像
INSERT INTO `inv_warehouse` (`id`, `tenant_id`, `warehouse_code`, `warehouse_name`, `country_code`, `api_base_url`, `status`) VALUES
(301, 1, 'US_WEST', '美西洛杉矶海外仓（谷仓合作）', 'US', 'http://127.0.0.1:8080/api/mock/wms/US_WEST', 1),
(302, 1, 'SEA_SG',  '新加坡樟宜海外仓（极兔合作）', 'SG', 'http://127.0.0.1:8080/api/mock/wms/SEA_SG',  1);

INSERT INTO `inv_overseas_stock` (`id`, `tenant_id`, `warehouse_id`, `warehouse_code`, `sku_id`, `sku_code`, `physical_stock`, `locked_stock`, `available_stock`, `reconcile_diff`, `last_reconcile_time`) VALUES
(401, 1, 301, 'US_WEST', 2001, 'SKU-A01', 150, 2, 148, 0, NOW()),
(402, 1, 301, 'US_WEST', 2002, 'SKU-A02', 80,  0, 80,  0, NOW()),
(403, 1, 301, 'US_WEST', 2003, 'SKU-B01', 120, 1, 119, 0, NOW()),
(404, 1, 302, 'SEA_SG',  2001, 'SKU-A01', 90,  1, 89,  0, NOW()),
(405, 1, 302, 'SEA_SG',  2004, 'SKU-C01', 60,  0, 60,  0, NOW());

-- 5. 分仓规则
INSERT INTO `oms_warehouse_rule` (`id`, `tenant_id`, `rule_name`, `country_code`, `priority_warehouse_id`, `backup_warehouse_id`, `max_weight_g`, `priority_no`, `enabled`) VALUES
(1, 1, '美国订单优先美西仓', 'US', 301, NULL, 15000, 1, 1),
(2, 1, '新加坡订单优先樟宜仓', 'SG', 302, NULL, 10000, 1, 1);

-- 6. 参考汇率
INSERT INTO `fms_currency_rate` (`currency`, `rate_to_cny`) VALUES
('CNY', 1.0000),
('USD', 7.2000),
('SGD', 5.3500),
('EUR', 7.8000),
('GBP', 9.1000);

-- 7. 示例订单、明细、状态日志、物流运单
INSERT INTO `oms_order_main` (`id`, `tenant_id`, `order_no`, `shop_id`, `platform`, `site`, `platform_order_id`, `order_status`, `buyer_name`, `country_code`, `address_detail`, `currency`, `total_amount`, `total_weight_g`, `warehouse_id`, `hold_reason`, `pay_time_utc`, `create_time`) VALUES
(501, 1, 'YM202612200001', 101, 'AMAZON', 'US', '114-8829102-331001', 'SHIPPED',       'John Miller',  'US', 'Los Angeles, CA 90015, USA',       'USD', 69.98, 760,  301, '', UTC_TIMESTAMP() - INTERVAL 2 DAY, NOW() - INTERVAL 2 DAY),
(502, 1, 'YM202612210002', 102, 'TIKTOK', 'US', 'TTUS-20261221-8892', 'WAIT_ALLOCATE', 'Emily Carter', 'US', 'Austin, TX 78701, USA',            'USD', 26.99, 950,  301, '', UTC_TIMESTAMP() - INTERVAL 6 HOUR, NOW() - INTERVAL 6 HOUR),
(503, 1, 'YM202612220003', 103, 'SHOPEE', 'SG', '261222SG99104X',     'SHIPPED',       'Tan Wei Ming', 'SG', 'Orchard Rd 238, Singapore 238851', 'SGD', 48.00, 380,  302, '', UTC_TIMESTAMP() - INTERVAL 1 DAY, NOW() - INTERVAL 1 DAY),
(504, 1, 'YM202612220004', 101, 'AMAZON', 'US', '114-9930211-552004', 'MANUAL_HOLD',   'Alex Brooks',  'US', 'PO BOX 4412, Alaska, USA',         'USD', 34.99, 380,  NULL, '偏远地区PO BOX地址需人工审单确认尾程渠道', UTC_TIMESTAMP() - INTERVAL 3 HOUR, NOW() - INTERVAL 3 HOUR);

INSERT INTO `oms_order_item` (`tenant_id`, `order_id`, `order_no`, `sku_id`, `sku_code`, `qty`, `unit_price`, `sub_total`) VALUES
(1, 501, 'YM202612200001', 2001, 'SKU-A01', 2, 34.99, 69.98),
(1, 502, 'YM202612210002', 2003, 'SKU-B01', 1, 26.99, 26.99),
(1, 503, 'YM202612220003', 2001, 'SKU-A01', 1, 48.00, 48.00),
(1, 504, 'YM202612220004', 2001, 'SKU-A01', 1, 34.99, 34.99);

INSERT INTO `oms_order_status_log` (`tenant_id`, `order_no`, `from_status`, `to_status`, `event_type`, `operator`, `remark`) VALUES
(1, 'YM202612200001', 'WAIT_ALLOCATE', 'PUSHED_WMS', 'ALLOCATE_AND_PUSH', 'SYSTEM', '规则命中美西洛杉矶海外仓并推单'),
(1, 'YM202612200001', 'PUSHED_WMS',    'SHIPPED',    'WMS_SHIPPED',       'WMS_CALLBACK', 'USPS 揽收并回传亚马逊运单号'),
(1, 'YM202612220003', 'PUSHED_WMS',    'SHIPPED',    'WMS_SHIPPED',       'WMS_CALLBACK', 'NinjaVan 揽收并回传Shopee'),
(1, 'YM202612220004', 'WAIT_ALLOCATE', 'MANUAL_HOLD','HOLD_FOR_AUDIT',    'SYSTEM', '偏远地区PO BOX地址自动挂起人工审单');

INSERT INTO `oms_shipment_info` (`tenant_id`, `order_no`, `warehouse_id`, `wms_outbound_no`, `carrier_code`, `tracking_no`, `deliver_status`, `platform_callback_status`, `ship_time_utc`) VALUES
(1, 'YM202612200001', 301, 'WMS-OUT-US-9001', 'USPS',     '9400111899223344556677', 'IN_TRANSIT', 'SUCCESS', UTC_TIMESTAMP() - INTERVAL 1 DAY),
(1, 'YM202612220003', 302, 'WMS-OUT-SG-7002', 'NINJAVAN', 'NVSG2026122200912',      'IN_TRANSIT', 'SUCCESS', UTC_TIMESTAMP() - INTERVAL 12 HOUR);

-- 8. 示例财务明细与毛利（含 1 笔差异标红演示单）
INSERT INTO `fms_fee_detail` (`tenant_id`, `order_no`, `shop_id`, `fee_type`, `orig_currency`, `orig_amount`, `exchange_rate`, `cny_amount`, `bill_date`, `source_ref_no`) VALUES
(1, 'YM202612200001', 101, 'PAYOUT',      'USD',  69.98, 7.2000, 503.86, CURDATE(), 'AMZ-SETTLE-001'),
(1, 'YM202612200001', 101, 'COMMISSION',  'USD',  10.50, 7.2000,  75.60, CURDATE(), 'AMZ-COMM-001'),
(1, 'YM202612200001', 101, 'WMS_FREIGHT', 'USD',   7.80, 7.2000,  56.16, CURDATE(), 'WMS-BILL-001'),
(1, 'YM202612220003', 103, 'PAYOUT',      'SGD',  48.00, 5.3500, 256.80, CURDATE(), 'SHP-SETTLE-003'),
(1, 'YM202612220003', 103, 'COMMISSION',  'SGD',   4.32, 5.3500,  23.11, CURDATE(), 'SHP-COMM-003'),
(1, 'YM202612220003', 103, 'WMS_FREIGHT', 'SGD',  26.00, 5.3500, 139.10, CURDATE(), 'WMS-BILL-003');

INSERT INTO `fms_order_profit` (`tenant_id`, `order_no`, `shop_id`, `platform`, `revenue_cny`, `purchase_cost_cny`, `platform_fee_cny`, `wms_fee_cny`, `gross_profit_cny`, `profit_rate`, `reconcile_status`, `diff_remark`) VALUES
(1, 'YM202612200001', 101, 'AMAZON', 503.86, 136.00, 75.60, 56.16, 236.10, 46.86, 'NORMAL',   '对账一致'),
(1, 'YM202612220003', 103, 'SHOPEE', 256.80,  68.00, 23.11, 139.10, 26.59, 10.35, 'DIFF_RED', '新加坡海外仓运费异常偏高(超出常规3.5倍)，待财务人工核查');

-- 9. 跨境业务知识库文档（故意包含 1 篇已失效 v1 旧条款 + 1 篇生效 v2 新条款，验证元数据过滤不串味！）
INSERT INTO `ai_kb_document` (`id`, `tenant_id`, `doc_code`, `title`, `doc_type`, `platform`, `site`, `version`, `is_active`, `file_url`, `content`, `chunk_count`) VALUES
(1, 1, 'DOC-AMZ-US-RET', 'Amazon 美国站退货与绩效红线规范(旧版v1已作废)', 'POLICY', 'AMAZON', 'US', 'v1', 0, '/minio/kb/amz_us_ret_v1.md',
 '【已作废旧版】2024年旧规则：Amazon美国站订单取消率(CR)上限为5%，退货受理窗口为14天，无需提供美国本土退货地址。', 1),

(2, 1, 'DOC-AMZ-US-RET', 'Amazon 美国站退货与绩效红线规范(现行v2)', 'POLICY', 'AMAZON', 'US', 'v2', 1, '/minio/kb/amz_us_ret_v2.md',
 'Amazon 美国站现行政策规定：1. 卖家自配送(FBM/海外仓)订单取消率(CR)必须严格控制在 2.5% 以下，迟发率(LSR)必须低于 4%，有效追踪率(VTR)必须高于 95%，否则将触发账户绩效警告或限制销售。2. 美国站常规退货窗口为买家签收后 30 天内，自配送卖家必须提供美国本土退货地址(如美西洛杉矶海外仓)或提供预付费退货标签(Prepaid Return Label)，若 48 小时未处理退货申请，亚马逊将自动批准退款且不退货。3. 禁止上架未经授权的品牌词、侵犯外观专利产品及缺少 FCC 认证的带电 3C 无线充产品。', 1),

(3, 1, 'DOC-TT-US-SHIP', 'TikTok Shop 美区履约时效与违规考核规范', 'POLICY', 'TIKTOK', 'US', 'v1', 1, '/minio/kb/tt_us_ship_v1.md',
 'TikTok Shop 美区(US)跨境及本土海外仓店铺履约要求：1. 订单支付后必须在 2 个工作日内由海外仓完成揽收扫描(RTS 并产生真实 USPS/UPS 首条揽收轨迹)，超期未扫描计入延迟履约率(LDR)，LDR 超过 4% 将被扣分和限制每日单量上限。2. 严禁虚构运单号或异地发货，ERP 回传运单号必须与海外仓实际出库承运商完全一致。3. 达人带货大促期间若因超卖导致卖家主动取消订单，单笔最高扣 2 分且影响店铺体验分(SPS)。', 1),

(4, 1, 'DOC-SHP-SG-POL', 'Shopee 新加坡站(SG)售后退货与佣金费率说明', 'POLICY', 'SHOPEE', 'SG', 'v1', 1, '/minio/kb/shp_sg_pol_v1.md',
 'Shopee 新加坡站(SG)现行运营规则：1. 买家在订单妥投后享有 7 天(部分商城商品 15 天)无理由退货退款窗口，海外仓收到退货后需在 2 个工作日内完成良品/残次品判定。2. 平台基础佣金率约为 6%~9%(含交易手续费约 2%)，不同类目参与免运活动(FSS)需额外承担 4%~5% 活动服务费。3. 发货超时(DTS 超过 2 天)将被记罚分，单季度累计 3 分将失去活动报名资格。', 1),

(5, 1, 'DOC-CUSTOMS-VAT', '欧美与东南亚跨境头程清关及 VAT/消费税常识指南', 'CUSTOMS_VAT', 'ALL', 'ALL', 'v1', 1, '/minio/kb/customs_vat_v1.md',
 '跨境出口清关与税务常识：1. 头程备货入第三方海外仓阶段一次性完成正式报关清关，买家在平台下单后的海外仓尾程派送不做二次清关。2. 美国站(US)采用各州销售税(Sales Tax)，由 Amazon/TikTok Shop 等平台作为 Marketplace Facilitator 代扣代缴，卖家重点确保 3C 电子类目具备 FCC/UL 认证及正确 HS 编码。3. 欧盟站(EU)实行 VAT 增值税(如德国 19%、法国 20%)，使用欧洲海外仓必须提前注册对应国 VAT 税号并按期申报。4. 新加坡站(SG)对进口低值及海外仓商品征收 9% 商品及服务税(GST)。', 1),

(6, 1, 'DOC-WMS-US-SOP', '美西洛杉矶海外仓(US_WEST)发货与异常件处置 SOP', 'WMS_SOP', 'ALL', 'US', 'v1', 1, '/minio/kb/wms_us_west_sop.md',
 '美西洛杉矶海外仓(US_WEST)标准操作规范：1. 截单时间为美西时间每日 14:00，截单前通过 ERP 推送的出库单当日完成拣货打包并交接 USPS/UPS。2. 单包裹最大受理重量为 15kg(15000g)，若订单超重、目的地址为 PO BOX 邮箱或夏威夷/阿拉斯加偏远地区，ERP 自动挂起为人工审单(MANUAL_HOLD)，需运营核对运费后人工放行。3. 发货后超过 15 天仍无妥投轨迹，ERP 定时任务自动标为超时未签收预警，客服需在 24 小时内向海外仓发起丢件开查(Claim)申请。4. 每日凌晨 02:00 ERP 通过 HTTP API 与海外仓执行全量库存镜像对账，若盘亏超过 3 件需立即冻结相关 SKU 促销并通知仓管复盘。', 1),

(7, 1, 'DOC-WMS-SG-SOP', '新加坡樟宜海外仓(SEA_SG)退货质检与库存同步规范', 'WMS_SOP', 'SHOPEE', 'SG', 'v1', 1, '/minio/kb/wms_sea_sg_sop.md',
 '新加坡樟宜海外仓(SEA_SG)作业规范：1. 常规尾程承运商为 NinjaVan，新加坡本岛派送时效 1~3 个工作日，单件常规运费约 3.5~6.5 SGD。2. 若账单出现单件尾程运费超过 15 SGD 的情况，通常为体积重计费误差或偏远附加费，财务对账模块会自动标红差异(DIFF_RED)，需联系海外仓客服复核复秤。3. 买家退货入仓后，外包装完好且功能正常判定为良品重新入可用库存，外盒破损或缺少配件判定为残次品隔离存放不计入可售库存。', 1),

(8, 1, 'DOC-FMS-RECON', '优脉云跨境 ERP 财务对账与防重复入账操作规范', 'AFTER_SALE', 'ALL', 'ALL', 'v1', 1, '/minio/kb/fms_recon_sop.md',
 '优脉云财务对账规范：1. 每日定时拉取平台结算账单(PAYOUT/COMMISSION/PAYMENT_FEE)与海外仓账单(WMS_OP/WMS_FREIGHT)，所有费用严格以 (order_no, fee_type) 联合唯一索引防重复入账。2. 单笔毛利公式：毛利(CNY) = 实收货款(CNY) - 采购成本(CNY) - 平台佣金与手续费(CNY) - 海外仓操作与运费(CNY)。3. 当单笔毛利率低于 15% 或出现负毛利、运费超常规 2 倍以上时，系统自动标记 DIFF_RED 差异预警，财务需在 3 个工作日内核实闭环。', 1);
