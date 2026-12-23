package com.youmai.erp.inventory.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("inv_overseas_stock")
public class InvOverseasStock {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long tenantId;
    private Long warehouseId;
    private String warehouseCode;
    private Long skuId;
    private String skuCode;
    private Integer physicalStock;
    private Integer lockedStock;
    private Integer availableStock;
    private Integer inTransitStock;
    private Integer defectiveStock;
    private Integer reconcileDiff;
    private LocalDateTime lastReconcileTime;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
