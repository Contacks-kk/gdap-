package com.lxr.gdap.module.personal.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.lxr.gdap.module.personal.entity.ContractSignInvite;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;

/**
 * Mapper interface for contract_sign_invite supporting atomic single-use invitation claiming.
 */
@Mapper
public interface ContractSignInviteMapper extends BaseMapper<ContractSignInvite> {

    /**
     * Atomically consume one use of an active unexpired personal signing invitation.
     */
    @Update("""
            UPDATE contract_sign_invite
            SET used_count = used_count + 1,
                claimed_by_user_id = #{userId},
                claimed_at = #{now},
                status = CASE WHEN used_count + 1 >= max_uses THEN 'CLAIMED' ELSE status END,
                updated_at = #{now}
            WHERE id = #{id}
              AND status = 'ACTIVE'
              AND used_count < max_uses
              AND expire_at > #{now}
            """)
    int claimAtomically(
            @Param("id") Long id,
            @Param("userId") Long userId,
            @Param("now") LocalDateTime now
    );
}
