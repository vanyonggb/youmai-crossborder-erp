package com.youmai.erp.scm.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@TableName("scm_supplier")
public class ScmSupplier {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long tenantId;
    private String supplierCode;
    private String supplierName;
    private String contactName;
    private String contactPhone;
    private String city;
    private Integer leadTimeDays;
    private String paymentTerms;
    private BigDecimal rating;
    private Integer status;
    private LocalDateTime createTime;
}
