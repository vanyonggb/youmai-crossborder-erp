package com.youmai.erp.oms.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@TableName("oms_order_main")
public class OmsOrderMain {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long tenantId;
    private String orderNo;
    private Long shopId;
    private String platform;
    private String site;
    private String platformOrderId;
    private String orderStatus;
    private String buyerName;
    private String countryCode;
    private String addressDetail;
    private String currency;
    private BigDecimal totalAmount;
    private Integer totalWeightG;
    private Long warehouseId;
    private String holdReason;
    private LocalDateTime payTimeUtc;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
