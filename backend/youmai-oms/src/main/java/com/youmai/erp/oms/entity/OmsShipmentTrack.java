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
@TableName("oms_shipment_track")
public class OmsShipmentTrack {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long tenantId;
    private String orderNo;
    private String trackingNo;
    private String carrierCode;
    private String nodeCode;
    private String nodeTitle;
    private String location;
    private LocalDateTime eventTimeUtc;
    private LocalDateTime createTime;
}
