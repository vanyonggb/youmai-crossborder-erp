package com.youmai.erp.oms.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("oms_warehouse_rule")
public class OmsWarehouseRule {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long tenantId;
    private String ruleName;
    private String countryCode;
    private Long priorityWarehouseId;
    private Long backupWarehouseId;
    private Integer maxWeightG;
    private Integer priorityNo;
    private Integer enabled;
    private LocalDateTime createTime;
}
