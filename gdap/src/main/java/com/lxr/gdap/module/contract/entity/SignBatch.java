package com.lxr.gdap.module.contract.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * Batch contract launch header entity mapped to sign_batch.
 */
@Data
@TableName("sign_batch")
public class SignBatch {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long orgId;
    private String batchNo;
    private Long templateVersionId;
    private String title;
    private Integer totalCount;
    private Integer completedCount;
    private String status;
    private Long createdByMemberId;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
