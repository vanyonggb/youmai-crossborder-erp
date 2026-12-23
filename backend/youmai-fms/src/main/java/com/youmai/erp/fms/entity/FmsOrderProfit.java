package com.youmai.erp.fms.entity;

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
@TableName("fms_order_profit")
public class FmsOrderProfit {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long tenantId;
    private String orderNo;
    private Long shopId;
    private String platform;
    private BigDecimal revenueCny;
    private BigDecimal purchaseCostCny;
    private BigDecimal platformFeeCny;
    private BigDecimal wmsFeeCny;
    private BigDecimal grossProfitCny;
    private BigDecimal profitRate;
    private String reconcileStatus;
    private String diffRemark;
    private LocalDateTime updateTime;
}
