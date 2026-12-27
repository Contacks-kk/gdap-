package com.lxr.gdap.module.contract.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.lxr.gdap.module.contract.entity.LaborContract;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.Map;

/**
 * Mapper interface for labor_contract with tenant-scoped dashboard aggregation queries.
 */
@Mapper
public interface LaborContractMapper extends BaseMapper<LaborContract> {

    /**
     * Aggregate confirmed blockchain evidence counts and average latency strictly within an organization.
     */
    @Select("""
            SELECT COUNT(*) AS total_count,
                   COALESCE(AVG(pure_chain_ms), 0) AS avg_pure_chain_ms,
                   COALESCE(AVG(total_api_ms), 0) AS avg_total_api_ms
            FROM blockchain_record
            WHERE org_id = #{orgId}
              AND chain_status = 'CONFIRMED'
            """)
    Map<String, Object> selectChainMetricsByOrg(@Param("orgId") Long orgId);

    /**
     * Aggregate anti-tampering verification counts strictly within an organization.
     */
    @Select("""
            SELECT COUNT(*) AS total_count,
                   COALESCE(SUM(CASE WHEN verify_result = 'MATCHED' THEN 1 ELSE 0 END), 0) AS matched_count,
                   COALESCE(SUM(CASE WHEN verify_result = 'TAMPERED' THEN 1 ELSE 0 END), 0) AS tampered_count
            FROM verify_record
            WHERE org_id = #{orgId}
            """)
    Map<String, Object> selectVerifyMetricsByOrg(@Param("orgId") Long orgId);
}
