package com.youmai.erp.inventory.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@TableName("mdm_product_sku")
public class MdmProductSku {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long tenantId;
    private Long spuId;
    private String skuCode;
    private String specName;
    private Integer weightG;
    private BigDecimal purchaseCostCny;
    private BigDecimal headFreightCny;
    private BigDecimal avgDailySales;
    private BigDecimal salePriceUsd;
    private Integer status;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
    private Integer deleted;
}
