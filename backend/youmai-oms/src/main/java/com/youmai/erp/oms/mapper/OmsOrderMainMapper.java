package com.youmai.erp.oms.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.youmai.erp.oms.entity.OmsOrderMain;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface OmsOrderMainMapper extends BaseMapper<OmsOrderMain> {

    /**
     * 状态机底层防并发错发条件乐观更新：必须带上原状态 WHERE order_status = #{fromStatus}
     */
    @Update("UPDATE oms_order_main SET order_status = #{toStatus}, warehouse_id = COALESCE(#{warehouseId}, warehouse_id), " +
            "hold_reason = COALESCE(#{holdReason}, hold_reason) " +
            "WHERE order_no = #{orderNo} AND order_status = #{fromStatus}")
    int casUpdateOrderStatus(@Param("orderNo") String orderNo,
                             @Param("fromStatus") String fromStatus,
                             @Param("toStatus") String toStatus,
                             @Param("warehouseId") Long warehouseId,
                             @Param("holdReason") String holdReason);
}
