package com.youmai.erp.scm.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@TableName("scm_head_shipment_item")
public class ScmHeadShipmentItem {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long shipmentId;
    private String shipmentNo;
    private Long skuId;
    private String skuCode;
    private Integer qty;
    private BigDecimal allocatedFreightPerUnitCny;
}
