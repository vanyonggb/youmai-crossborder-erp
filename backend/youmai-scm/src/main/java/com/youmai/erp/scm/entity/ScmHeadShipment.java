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
@TableName("scm_head_shipment")
public class ScmHeadShipment {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long tenantId;
    private String shipmentNo;
    private Long targetWarehouseId;
    private String targetWarehouseCode;
    private String transportMode;
    private String carrierName;
    private String hsCode;
    private String customsStatus;
    private String shipmentStatus;
    private Integer boxCount;
    private BigDecimal boxLengthCm;
    private BigDecimal boxWidthCm;
    private BigDecimal boxHeightCm;
    private BigDecimal actualWeightKg;
    private BigDecimal volumetricWeightKg;
    private BigDecimal chargeableWeightKg;
    private BigDecimal freightRateCnyKg;
    private BigDecimal totalFreightCny;
    private Integer etaDays;
    private String creator;
    private LocalDateTime receivedTime;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
