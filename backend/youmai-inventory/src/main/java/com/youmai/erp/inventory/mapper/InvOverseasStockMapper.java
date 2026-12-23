package com.youmai.erp.inventory.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.youmai.erp.inventory.entity.InvOverseasStock;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface InvOverseasStockMapper extends BaseMapper<InvOverseasStock> {

    @Update("UPDATE inv_overseas_stock SET available_stock = available_stock - #{qty}, locked_stock = locked_stock + #{qty} " +
            "WHERE warehouse_id = #{warehouseId} AND sku_id = #{skuId} AND available_stock >= #{qty}")
    int lockStockInDb(@Param("warehouseId") Long warehouseId, @Param("skuId") Long skuId, @Param("qty") int qty);

    @Update("UPDATE inv_overseas_stock SET available_stock = available_stock + #{qty}, locked_stock = GREATEST(0, locked_stock - #{qty}) " +
            "WHERE warehouse_id = #{warehouseId} AND sku_id = #{skuId}")
    int releaseStockInDb(@Param("warehouseId") Long warehouseId, @Param("skuId") Long skuId, @Param("qty") int qty);

    @Update("UPDATE inv_overseas_stock SET physical_stock = GREATEST(0, physical_stock - #{qty}), locked_stock = GREATEST(0, locked_stock - #{qty}) " +
            "WHERE warehouse_id = #{warehouseId} AND sku_id = #{skuId}")
    int deductShippedStockInDb(@Param("warehouseId") Long warehouseId, @Param("skuId") Long skuId, @Param("qty") int qty);
}
