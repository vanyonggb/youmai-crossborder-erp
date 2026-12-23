package com.youmai.erp.oms.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@TableName("oms_shipment_info")
public class OmsShipmentInfo {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long tenantId;
    private String orderNo;
    private Long warehouseId;
    private String wmsOutboundNo;
    private String carrierCode;
    private String trackingNo;
    private String deliverStatus;
    private String platformCallbackStatus;
    private String claimStatus;
    private String claimRemark;
    private LocalDateTime shipTimeUtc;
    private LocalDateTime deliverTimeUtc;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
