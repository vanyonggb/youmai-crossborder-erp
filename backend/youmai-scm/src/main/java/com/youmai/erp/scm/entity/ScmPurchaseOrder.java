package com.youmai.erp.scm.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@TableName("scm_purchase_order")
public class ScmPurchaseOrder {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long tenantId;
    private String poNo;
    private Long supplierId;
    private String supplierName;
    private Long skuId;
    private String skuCode;
    private Integer qty;
    private BigDecimal unitCostCny;
    private BigDecimal totalAmountCny;
    private String poStatus;
    private String targetWarehouseCode;
    private String creator;
    private String remark;
    private LocalDateTime receivedTime;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
