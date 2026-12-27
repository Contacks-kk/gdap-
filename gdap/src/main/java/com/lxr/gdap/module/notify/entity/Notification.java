package com.lxr.gdap.module.notify.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * Organization-tagged in-app notification entity mapped to notification.
 */
@Data
@TableName("notification")
public class Notification {

    @TableId(type = IdType.AUTO)
    private Long id;
    private String eventId;
    private Long orgId;
    private String orgName;
    private Long userId;
    private String bizType;
    private Long bizId;
    private String targetPath;
    private String title;
    private String content;
    private Integer readStatus;
    private LocalDateTime readAt;
    private LocalDateTime createdAt;
}
