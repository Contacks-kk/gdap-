package com.lxr.gdap.module.sign.service;

import com.lxr.gdap.common.api.ResultCode;
import com.lxr.gdap.common.constant.CommonConstants;
import com.lxr.gdap.common.constant.ContractWorkflowConstants;
import com.lxr.gdap.common.exception.BusinessException;
import com.lxr.gdap.module.contract.entity.ContractVersion;
import com.lxr.gdap.module.contract.entity.LaborContract;
import com.lxr.gdap.module.sign.entity.SignTask;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Objects;

/**
 * Pure domain invariant validator for contract immutability, enterprise-seal-first order, and signing transitions.
 */
@Component
public class SignOrderValidator {

    /**
     * Verify that a contract and its final version are not already finalized or anchored on chain.
     */
    public void assertContractMutable(LaborContract contract, ContractVersion finalVersion) {
        if (contract == null) {
            throw new BusinessException(ResultCode.NOT_FOUND, "Contract not found");
        }

        // Invariant: ON_CHAIN, SIGNED, or CONFIRMED final version is strictly immutable
        if (ContractWorkflowConstants.CONTRACT_STATUS_ON_CHAIN.equals(contract.getStatus())
                || ContractWorkflowConstants.CONTRACT_STATUS_SIGNED.equals(contract.getStatus())
                || ContractWorkflowConstants.CHAIN_STATUS_CONFIRMED.equals(contract.getChainStatus())) {
            throw new BusinessException(
                    ResultCode.CONTRACT_IMMUTABLE,
                    "Finalized or anchored contract cannot be modified, overwritten, or deleted"
            );
        }
        if (finalVersion != null
                && Objects.equals(CommonConstants.FLAG_YES, finalVersion.getIsFinal())
                && (ContractWorkflowConstants.CHAIN_STATUS_CONFIRMED.equals(finalVersion.getChainStatus())
                || ContractWorkflowConstants.VERSION_STAGE_FINAL_SIGNED.equals(finalVersion.getVersionStage()))) {
            throw new BusinessException(
                    ResultCode.CONTRACT_IMMUTABLE,
                    "Finalized or anchored contract version is strictly immutable"
            );
        }
    }

    /**
     * Validate that a SEAL_STAMP task can legally be stamped by an authorized member of the owning organization.
     */
    public void validateSealExecution(LaborContract contract, SignTask task, Long orgId) {
        if (contract == null) {
            throw new BusinessException(ResultCode.NOT_FOUND, "Contract not found");
        }
        if (task == null) {
            throw new BusinessException(ResultCode.NOT_FOUND, "Sign task not found");
        }

        // Enforce strict tenant isolation across contract and task
        if (!Objects.equals(orgId, contract.getOrgId()) || !Objects.equals(orgId, task.getOrgId())) {
            throw new BusinessException(ResultCode.FORBIDDEN, "Cross-organization sealing attempt rejected");
        }
        if (!ContractWorkflowConstants.TASK_TYPE_SEAL_STAMP.equals(task.getTaskType())) {
            throw new BusinessException(ResultCode.SIGN_ORDER_VIOLATION, "Task is not an enterprise SEAL_STAMP task");
        }
        if (ContractWorkflowConstants.TASK_STATUS_COMPLETED.equals(task.getTaskStatus())) {
            throw new BusinessException(ResultCode.SIGN_ORDER_VIOLATION, "Duplicate sealing rejected: task already completed");
        }
        if (!ContractWorkflowConstants.TASK_STATUS_PENDING.equals(task.getTaskStatus())) {
            throw new BusinessException(
                    ResultCode.SIGN_ORDER_VIOLATION,
                    "Inactive SEAL_STAMP task rejected: current status=" + task.getTaskStatus()
            );
        }

        // Original contract sealing requires PENDING_SEAL status; amendment sealing leaves contract ON_CHAIN
        if (task.getAmendmentId() == null
                && !ContractWorkflowConstants.CONTRACT_STATUS_PENDING_SEAL.equals(contract.getStatus())) {
            throw new BusinessException(
                    ResultCode.CONFLICT,
                    "Contract status does not allow enterprise sealing: " + contract.getStatus()
            );
        }
    }

    /**
     * Validate that an EMPLOYEE_SIGN task can legally execute without violating enterprise-seal-first ordering.
     */
    public void validateSignExecution(
            LaborContract contract,
            SignTask targetTask,
            List<SignTask> allTasks,
            Long operatorUserId
    ) {
        if (contract == null) {
            throw new BusinessException(ResultCode.NOT_FOUND, "Contract not found");
        }
        if (targetTask == null) {
            throw new BusinessException(ResultCode.NOT_FOUND, "Sign task not found");
        }

        if (!ContractWorkflowConstants.TASK_TYPE_EMPLOYEE_SIGN.equals(targetTask.getTaskType())) {
            throw new BusinessException(
                    ResultCode.SIGN_ORDER_VIOLATION,
                    "Only EMPLOYEE_SIGN tasks can be executed through the sign endpoint"
            );
        }

        // Guard contract lifecycle status
        if (ContractWorkflowConstants.CONTRACT_STATUS_ON_CHAIN.equals(contract.getStatus())
                || ContractWorkflowConstants.CONTRACT_STATUS_SIGNED.equals(contract.getStatus())) {
            throw new BusinessException(
                    ResultCode.CONTRACT_IMMUTABLE,
                    "Contract signing is already finalized"
            );
        }
        if (!ContractWorkflowConstants.CONTRACT_STATUS_PENDING_SIGN.equals(contract.getStatus())
                && !ContractWorkflowConstants.CONTRACT_STATUS_PENDING_EMPLOYEE_SIGN.equals(contract.getStatus())
                && !ContractWorkflowConstants.CONTRACT_STATUS_PARTIALLY_SIGNED.equals(contract.getStatus())) {
            throw new BusinessException(
                    ResultCode.CONFLICT,
                    "Contract status does not allow employee signing: " + contract.getStatus()
            );
        }

        // Guard duplicate or inactive task execution
        if (ContractWorkflowConstants.TASK_STATUS_COMPLETED.equals(targetTask.getTaskStatus())) {
            throw new BusinessException(
                    ResultCode.SIGN_ORDER_VIOLATION,
                    "Duplicate signing rejected: task already completed"
            );
        }
        if (!ContractWorkflowConstants.TASK_STATUS_PENDING.equals(targetTask.getTaskStatus())) {
            throw new BusinessException(
                    ResultCode.SIGN_ORDER_VIOLATION,
                    "Out-of-order or inactive signing task rejected: current status=" + targetTask.getTaskStatus()
            );
        }

        // Require claimed assignee matching the authenticated operator
        if (targetTask.getAssigneeUserId() == null) {
            throw new BusinessException(
                    ResultCode.FORBIDDEN,
                    "Signing task is unassigned; claim the contract via invitation link first"
            );
        }
        if (operatorUserId == null || !Objects.equals(targetTask.getAssigneeUserId(), operatorUserId)) {
            throw new BusinessException(
                    ResultCode.FORBIDDEN,
                    "Only the assigned signer may execute this signing task"
            );
        }

        // Strictly verify every lower sign_order task (including enterprise SEAL_STAMP) is COMPLETED
        if (allTasks != null && targetTask.getSignOrder() != null) {
            for (SignTask task : allTasks) {
                if (task.getSignOrder() != null
                        && task.getSignOrder() < targetTask.getSignOrder()
                        && !ContractWorkflowConstants.TASK_STATUS_COMPLETED.equals(task.getTaskStatus())) {
                    throw new BusinessException(
                            ResultCode.SIGN_ORDER_VIOLATION,
                            "Previous step (order=" + task.getSignOrder() + ", type=" + task.getTaskType() + ") has not completed"
                    );
                }
            }
        }
    }

    /**
     * Validate that a task can be rejected by the current operator.
     */
    public void validateRejectExecution(
            LaborContract contract,
            SignTask targetTask,
            List<SignTask> allTasks,
            Long operatorUserId,
            boolean hasSealPermission
    ) {
        if (contract == null) {
            throw new BusinessException(ResultCode.NOT_FOUND, "Contract not found");
        }
        if (targetTask == null) {
            throw new BusinessException(ResultCode.NOT_FOUND, "Sign task not found");
        }

        if (ContractWorkflowConstants.TASK_TYPE_SEAL_STAMP.equals(targetTask.getTaskType())) {
            if (!hasSealPermission) {
                throw new BusinessException(
                        ResultCode.PERMISSION_DENIED,
                        "Missing seal:company_stamp permission to reject a sealing task"
                );
            }
            if (!ContractWorkflowConstants.TASK_STATUS_PENDING.equals(targetTask.getTaskStatus())) {
                throw new BusinessException(
                        ResultCode.SIGN_ORDER_VIOLATION,
                        "Inactive SEAL_STAMP task cannot be rejected: current status=" + targetTask.getTaskStatus()
                );
            }
            return;
        }

        if (ContractWorkflowConstants.TASK_TYPE_AMENDMENT_CONFIRM.equals(targetTask.getTaskType())) {
            if (!ContractWorkflowConstants.TASK_STATUS_PENDING.equals(targetTask.getTaskStatus())) {
                throw new BusinessException(
                        ResultCode.SIGN_ORDER_VIOLATION,
                        "Inactive AMENDMENT_CONFIRM task cannot be rejected"
                );
            }
            if (operatorUserId == null || !Objects.equals(targetTask.getAssigneeUserId(), operatorUserId)) {
                throw new BusinessException(
                        ResultCode.FORBIDDEN,
                        "Only the target employee may reject this amendment task"
                );
            }
            return;
        }

        validateSignExecution(contract, targetTask, allTasks, operatorUserId);
    }
}
