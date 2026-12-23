package com.youmai.erp.fms.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@TableName("fms_fee_detail")
public class FmsFeeDetail {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long tenantId;
    private String orderNo;
    private Long shopId;
    private String feeType;
    private String origCurrency;
    private BigDecimal origAmount;
    private BigDecimal exchangeRate;
    private BigDecimal cnyAmount;
    private LocalDate billDate;
    private String sourceRefNo;
    private LocalDateTime createTime;
}
