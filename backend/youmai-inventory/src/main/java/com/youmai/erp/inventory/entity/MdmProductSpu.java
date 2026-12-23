package com.youmai.erp.inventory.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("mdm_product_spu")
public class MdmProductSpu {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long tenantId;
    private String spuCode;
    private String nameCn;
    private String nameEn;
    private String category;
    private String certFileUrl;
    private Integer status;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
    private Integer deleted;
}
