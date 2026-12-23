package com.youmai.erp.fms.entity;

import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@TableName("fms_currency_rate")
public class FmsCurrencyRate {
    @TableId
    private String currency;
    private BigDecimal rateToCny;
    private LocalDateTime updateTime;
}
