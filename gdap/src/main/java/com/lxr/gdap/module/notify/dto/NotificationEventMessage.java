package com.lxr.gdap.module.notify.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * Serializable notification event payload transported through Redis Stream and fallback persistence.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class NotificationEventMessage {

    private String eventId;
    private Long userId;
    private Long orgId;
    private String orgName;
    private String bizType;
    private Long bizId;
    private Long contractId;
    private Long taskId;
    private String title;
    private String content;
    private String targetPath;
    private LocalDateTime createdAt;
}
