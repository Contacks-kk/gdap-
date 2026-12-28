<script lang="ts" setup>
import type {
  ContractStatus,
  EvidenceStatus,
  MemberStatus,
  SignerStatus,
  SignTaskStatus,
  UserRole,
  VerifyStatus
} from "@@/types/domain"

interface Props {
  kind: "contract" | "evidence" | "verify" | "role" | "task" | "signer" | "member" | "templateVersion" | "amendment"
  value?: ContractStatus | EvidenceStatus | VerifyStatus | UserRole | SignTaskStatus | SignerStatus | MemberStatus | string | null
}

const props = defineProps<Props>()

type TagType = "primary" | "success" | "warning" | "danger" | "info"

const NEUTRAL_VALUES = new Set([
  "DRAFT",
  "EXPIRED",
  "REVOKED",
  "NONE",
  "NOT_FOUND",
  "WAITING",
  "CANCELLED",
  "LEFT"
])

const isNeutral = computed(() => NEUTRAL_VALUES.has(props.value || ""))

const tagMeta = computed<{ label: string; type: TagType }>(() => {
  const val = props.value || ""

  if (props.kind === "contract") {
    const map: Record<string, { label: string; type: TagType }> = {
      DRAFT: {
        label: "草稿",
        type: "info"
      },
      PENDING_SEAL: {
        label: "待企业盖章",
        type: "warning"
      },
      PENDING_EMPLOYEE_SIGN: {
        label: "待员工签署",
        type: "primary"
      },
      PENDING_SIGN: {
        label: "待签署",
        type: "warning"
      },
      PARTIALLY_SIGNED: {
        label: "部分签署",
        type: "primary"
      },
      SIGNED: {
        label: "已签署",
        type: "success"
      },
      ON_CHAIN: {
        label: "已上链存证",
        type: "success"
      },
      EXPIRED: {
        label: "已过期",
        type: "info"
      },
      REJECTED: {
        label: "已拒签",
        type: "danger"
      },
      REVOKED: {
        label: "已撤销",
        type: "info"
      }
    }
    return map[val] || {
      label: val || "未知状态",
      type: "info"
    }
  }

  if (props.kind === "evidence") {
    const map: Record<string, { label: string; type: TagType }> = {
      CONFIRMED: {
        label: "已上链确认",
        type: "success"
      },
      PENDING: {
        label: "上链处理中",
        type: "warning"
      },
      FAILED: {
        label: "存证失败",
        type: "danger"
      },
      NONE: {
        label: "未存证",
        type: "info"
      }
    }
    return map[val] || {
      label: val || "未知",
      type: "info"
    }
  }

  if (props.kind === "verify") {
    const map: Record<string, { label: string; type: TagType }> = {
      MATCHED: {
        label: "真实有效",
        type: "success"
      },
      TAMPERED: {
        label: "疑似篡改",
        type: "danger"
      },
      CHAIN_MISMATCH: {
        label: "链库不一致",
        type: "danger"
      },
      NOT_FOUND: {
        label: "未匹配存证",
        type: "info"
      }
    }
    return map[val] || {
      label: val || "未知",
      type: "info"
    }
  }

  if (props.kind === "task") {
    const map: Record<string, { label: string; type: TagType }> = {
      PENDING: {
        label: "待签署",
        type: "warning"
      },
      WAITING: {
        label: "等待前置签署",
        type: "info"
      },
      COMPLETED: {
        label: "已完成",
        type: "success"
      },
      REJECTED: {
        label: "已拒签",
        type: "danger"
      },
      CANCELLED: {
        label: "已取消",
        type: "info"
      }
    }
    return map[val] || {
      label: val || "未知",
      type: "info"
    }
  }

  if (props.kind === "signer") {
    const map: Record<string, { label: string; type: TagType }> = {
      PENDING: {
        label: "待签署",
        type: "warning"
      },
      SIGNED: {
        label: "已签署",
        type: "success"
      },
      REJECTED: {
        label: "已拒签",
        type: "danger"
      }
    }
    return map[val] || {
      label: val || "未知",
      type: "info"
    }
  }

  if (props.kind === "member") {
    const memberMap: Record<string, { label: string; type: TagType }> = {
      ACTIVE: {
        label: "在职启用",
        type: "success"
      },
      PENDING_APPROVAL: {
        label: "待审批",
        type: "warning"
      },
      LEFT: {
        label: "已离职存档",
        type: "info"
      },
      SUSPENDED: {
        label: "已暂停",
        type: "danger"
      }
    }
    return memberMap[val] || {
      label: val || "未知",
      type: "info"
    }
  }

  if (props.kind === "templateVersion") {
    const tplMap: Record<string, { label: string; type: TagType }> = {
      DRAFT: {
        label: "草稿",
        type: "info"
      },
      PUBLISHED: {
        label: "已发布上链",
        type: "success"
      },
      SUPERSEDED: {
        label: "已被新版本替代",
        type: "warning"
      },
      ARCHIVED: {
        label: "已归档",
        type: "warning"
      }
    }
    return tplMap[val] || {
      label: val || "未知",
      type: "info"
    }
  }

  if (props.kind === "amendment") {
    const amendMap: Record<string, { label: string; type: TagType }> = {
      DRAFT: {
        label: "草稿",
        type: "info"
      },
      PENDING_SEAL: {
        label: "待企业盖章",
        type: "warning"
      },
      SEALED: {
        label: "企业已盖章",
        type: "primary"
      },
      PENDING_EMPLOYEE: {
        label: "待员工确认",
        type: "warning"
      },
      ACCEPTED: {
        label: "员工已同意",
        type: "success"
      },
      APPROVED: {
        label: "已生效上链",
        type: "success"
      },
      ON_CHAIN: {
        label: "已生效上链",
        type: "success"
      },
      REJECTED: {
        label: "员工已拒绝",
        type: "danger"
      }
    }
    return amendMap[val] || {
      label: val || "未知",
      type: "info"
    }
  }

  const roleMap: Record<string, { label: string; type: TagType }> = {
    ORG_OWNER: {
      label: "组织所有者",
      type: "danger"
    },
    ORG_ADMIN: {
      label: "组织管理员",
      type: "primary"
    },
    HR_MANAGER: {
      label: "HR 主管",
      type: "primary"
    },
    HR_OPERATOR: {
      label: "HR 经办",
      type: "primary"
    },
    LEGAL_REVIEWER: {
      label: "法务审核",
      type: "warning"
    },
    ADMIN_HR: {
      label: "企业 HR 管理员",
      type: "primary"
    },
    EMPLOYEE: {
      label: "组织员工",
      type: "success"
    },
    VERIFIER: {
      label: "外部验真用户",
      type: "warning"
    }
  }
  return roleMap[val] || {
    label: val || "未分配",
    type: "info"
  }
})
</script>

<template>
  <el-tag
    :type="tagMeta.type"
    effect="light"
    size="small"
    class="status-tag"
    :class="{ 'is-neutral': isNeutral }"
  >
    <span class="status-tag-inner">
      <span class="status-dot" />
      <span>{{ tagMeta.label }}</span>
    </span>
  </el-tag>
</template>

<style lang="scss" scoped>
.status-tag {
  white-space: nowrap;
}

.status-tag-inner {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  white-space: nowrap;
}

.status-dot {
  width: 6px;
  height: 6px;
  border-radius: 999px;
  background-color: currentColor;
  flex-shrink: 0;
}

.status-tag.is-neutral {
  --el-tag-bg-color: var(--z-muted);
  --el-tag-border-color: var(--z-border);
  --el-tag-text-color: var(--z-ink-secondary);
}
</style>
