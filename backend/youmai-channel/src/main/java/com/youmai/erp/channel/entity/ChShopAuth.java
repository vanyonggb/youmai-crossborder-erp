package com.youmai.erp.channel.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("ch_shop_auth")
public class ChShopAuth {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long tenantId;
    private String shopName;
    private String platform;
    private String site;
    private String sellerId;
    private String currency;
    private String accessToken;
    private String refreshToken;
    private LocalDateTime tokenExpireAt;
    private String webhookSecret;
    private String authStatus;
    private LocalDateTime lastSyncAt;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
    private Integer deleted;
}
