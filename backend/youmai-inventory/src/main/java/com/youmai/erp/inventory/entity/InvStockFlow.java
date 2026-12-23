package com.youmai.erp.inventory.entity;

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
@TableName("inv_stock_flow")
public class InvStockFlow {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long tenantId;
    private String flowNo;
    private String orderNo;
    private Long warehouseId;
    private Long skuId;
    private String skuCode;
    private String bizType;
    private Integer changeQty;
    private Integer afterAvailable;
    private Integer afterLocked;
    private String remark;
    private LocalDateTime createTime;
}
