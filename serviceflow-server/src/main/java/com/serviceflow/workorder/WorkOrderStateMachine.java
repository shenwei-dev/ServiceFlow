package com.serviceflow.workorder;

import com.serviceflow.shared.exception.ErrorCode;
import com.serviceflow.shared.exception.ServiceFlowException;
import org.springframework.stereotype.Component;

import java.util.EnumSet;
import java.util.List;
import java.util.Set;






@Component
public class WorkOrderStateMachine {

    private static final Set<WorkOrderStatus> CANCELLABLE = EnumSet.of(
            WorkOrderStatus.PENDING_TRIAGE,
            WorkOrderStatus.PENDING_ASSIGNMENT,
            WorkOrderStatus.ASSIGNED,
            WorkOrderStatus.ACCEPTED,
            WorkOrderStatus.DIAGNOSING,
            WorkOrderStatus.PENDING_PARTS,
            WorkOrderStatus.PENDING_QUOTE_APPROVAL);

    private static final Set<WorkOrderStatus> REASSIGNABLE = EnumSet.of(
            WorkOrderStatus.ASSIGNED,
            WorkOrderStatus.ACCEPTED);

    public WorkOrderStatus validate(WorkOrderStatus from, WorkOrderAction action,
                                    TransitionContext context) {
        assertRole(context, action);
        assertVersion(context);
        assertEngineerOwnership(context);

        return switch (action) {
            case CREATE -> {
                if (from != null || !context.requiredFieldsComplete()) {
                    throw illegal(from, action);
                }
                yield WorkOrderStatus.PENDING_TRIAGE;
            }
            case CONFIRM -> {
                if (from != WorkOrderStatus.PENDING_TRIAGE
                        || !context.requiredFieldsComplete()
                        || context.priorityConfirmed() == null) {
                    throw illegal(from, action);
                }
                yield WorkOrderStatus.PENDING_ASSIGNMENT;
            }
            case CANCEL -> {
                if (from == null || !CANCELLABLE.contains(from)
                        || context.cancelReason() == null || context.cancelReason().isBlank()) {
                    throw illegal(from, action);
                }
                yield WorkOrderStatus.CANCELLED;
            }
            case DISPATCH -> {
                if (from != WorkOrderStatus.PENDING_ASSIGNMENT) {
                    throw illegal(from, action);
                }
                yield WorkOrderStatus.ASSIGNED;
            }
            case ACCEPT -> {
                if (from != WorkOrderStatus.ASSIGNED) {
                    throw illegal(from, action);
                }
                yield WorkOrderStatus.ACCEPTED;
            }
            case REJECT -> {
                if (from != WorkOrderStatus.ASSIGNED) {
                    throw illegal(from, action);
                }
                yield WorkOrderStatus.PENDING_ASSIGNMENT;
            }
            case REASSIGN -> {
                if (from == null || !REASSIGNABLE.contains(from)) {
                    throw illegal(from, action);
                }
                yield WorkOrderStatus.ASSIGNED;
            }
            case START_DIAGNOSIS -> {
                if (from != WorkOrderStatus.ACCEPTED) {
                    throw illegal(from, action);
                }
                yield WorkOrderStatus.DIAGNOSING;
            }
            case REQUEST_PARTS -> {
                if (from != WorkOrderStatus.DIAGNOSING) {
                    throw illegal(from, action);
                }
                yield WorkOrderStatus.PENDING_PARTS;
            }
            case PARTS_READY -> {
                if (from != WorkOrderStatus.PENDING_PARTS) {
                    throw illegal(from, action);
                }
                yield WorkOrderStatus.DIAGNOSING;
            }
            case SUBMIT_QUOTE -> {
                if (from != WorkOrderStatus.DIAGNOSING) {
                    throw illegal(from, action);
                }
                yield WorkOrderStatus.PENDING_QUOTE_APPROVAL;
            }
            case QUOTE_APPROVED -> {
                if (from != WorkOrderStatus.PENDING_QUOTE_APPROVAL) {
                    throw illegal(from, action);
                }
                yield WorkOrderStatus.REPAIRING;
            }
            case QUOTE_REJECTED -> {
                if (from != WorkOrderStatus.PENDING_QUOTE_APPROVAL) {
                    throw illegal(from, action);
                }
                yield WorkOrderStatus.DIAGNOSING;
            }
            case START_REPAIR -> {
                if (from != WorkOrderStatus.DIAGNOSING) {
                    throw illegal(from, action);
                }
                yield WorkOrderStatus.REPAIRING;
            }
            case SUBMIT_ACCEPTANCE -> {
                if (from != WorkOrderStatus.REPAIRING) {
                    throw illegal(from, action);
                }
                yield WorkOrderStatus.PENDING_ACCEPTANCE;
            }
            case ACCEPTANCE_APPROVED -> {
                if (from != WorkOrderStatus.PENDING_ACCEPTANCE) {
                    throw illegal(from, action);
                }
                yield WorkOrderStatus.COMPLETED;
            }
            case ACCEPTANCE_REJECTED -> {
                if (from != WorkOrderStatus.PENDING_ACCEPTANCE) {
                    throw illegal(from, action);
                }
                yield WorkOrderStatus.REPAIRING;
            }
            case CLOSE -> {
                if (from != WorkOrderStatus.COMPLETED) {
                    throw illegal(from, action);
                }
                yield WorkOrderStatus.CLOSED;
            }
        };
    }

    public boolean isCancellable(WorkOrderStatus status) {
        return status != null && CANCELLABLE.contains(status);
    }

    private static void assertRole(TransitionContext context, WorkOrderAction action) {
        List<String> permissions = context.permissions();
        String required = switch (action) {
            case CREATE, CONFIRM -> "service-request:write";
            case CANCEL -> "work-order:cancel";
            case DISPATCH, REASSIGN -> "work-order:dispatch";
            case ACCEPT, REJECT, START_DIAGNOSIS, REQUEST_PARTS,
                    SUBMIT_QUOTE, START_REPAIR, SUBMIT_ACCEPTANCE -> "work-order:repair";
            
            case PARTS_READY -> "spare-part:write";
            case QUOTE_APPROVED, QUOTE_REJECTED -> "approval:decide";
            case ACCEPTANCE_APPROVED, ACCEPTANCE_REJECTED -> "work-order:accept";
            case CLOSE -> "work-order:close";
        };
        if (!permissions.contains(required)) {
            throw new ServiceFlowException(ErrorCode.FORBIDDEN,
                    "当前角色缺少执行该状态迁移所需的 " + required + " 权限");
        }
    }

    private static void assertVersion(TransitionContext context) {
        if (context.expectedVersion() == null || context.expectedVersion() < 0) {
            throw new ServiceFlowException(ErrorCode.CONCURRENT_MODIFICATION, "缺少有效的工单版本号");
        }
    }

    
    private static void assertEngineerOwnership(TransitionContext context) {
        if (context.requiresEngineerOwnership()
                && (context.actingUserId() == null
                || !context.actingUserId().equals(context.currentEngineerUserId()))) {
            throw new ServiceFlowException(ErrorCode.FORBIDDEN, "仅主责工程师可执行该迁移");
        }
    }

    private static ServiceFlowException illegal(WorkOrderStatus from, WorkOrderAction action) {
        return new ServiceFlowException(ErrorCode.ILLEGAL_STATE_TRANSITION,
                "非法状态迁移：" + (from == null ? "null" : from.name()) + " --" + action.name() + "-->");
    }

    public record TransitionContext(
            List<String> permissions,
            boolean requiredFieldsComplete,
            String priorityConfirmed,
            String cancelReason,
            Integer expectedVersion,
            Long actingUserId,
            Long currentEngineerUserId,
            boolean requiresEngineerOwnership) {
    }
}
