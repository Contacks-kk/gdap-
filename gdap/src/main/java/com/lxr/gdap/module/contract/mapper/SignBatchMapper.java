package com.lxr.gdap.module.contract.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.lxr.gdap.module.contract.entity.SignBatch;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

/**
 * Mapper interface for sign_batch.
 */
@Mapper
public interface SignBatchMapper extends BaseMapper<SignBatch> {

    /**
     * Atomically increment completed_count for a batch and mark COMPLETED when all contracts finish.
     */
    @Update("""
            UPDATE sign_batch
            SET completed_count = completed_count + 1,
                status = CASE WHEN completed_count + 1 >= total_count THEN 'COMPLETED' ELSE status END,
                updated_at = CURRENT_TIMESTAMP
            WHERE id = #{batchId}
              AND org_id = #{orgId}
            """)
    int incrementCompletedCount(@Param("batchId") Long batchId, @Param("orgId") Long orgId);
}
