package com.youmai.erp.oms.entity;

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
@TableName("oms_rma_order")
public class OmsRmaOrder {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long tenantId;
    private String rmaNo;
    private String orderNo;
    private Long shopId;
    private String platform;
    private Long warehouseId;
    private Long skuId;
    private String skuCode;
    private Integer qty;
    private String rmaType;
    private String reason;
    private String rmaStatus;
    private String qcResult;
    private String refundCurrency;
    private BigDecimal refundOrigAmount;
    private BigDecimal refundCnyAmount;
    private Integer financeSynced;
    private LocalDateTime deadlineUtc;
    private String operator;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
