package com.youmai.erp.inventory.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("inv_warehouse")
public class InvWarehouse {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long tenantId;
    private String warehouseCode;
    private String warehouseName;
    private String countryCode;
    private String apiBaseUrl;
    private Integer status;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
    private Integer deleted;
}
