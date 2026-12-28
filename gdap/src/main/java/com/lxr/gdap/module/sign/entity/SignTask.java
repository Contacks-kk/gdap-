package com.lxr.gdap.module.sign.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * Scheduled sealing, signing, and amendment confirmation task entity mapped to sign_task.
 */
@Data
@TableName("sign_task")
public class SignTask {

    @TableId(type = IdType.AUTO)
    private Long id;
    private String taskNo;
    private String scopeType;
    private Long orgId;
    private Long contractId;
    private Long amendmentId;
    private Long signerId;
    private String taskType;
    private Long assigneeMemberId;
    private Long assigneeUserId;
    private Integer signOrder;
    private String taskStatus;
    private LocalDateTime dueAt;
    private LocalDateTime completedAt;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
