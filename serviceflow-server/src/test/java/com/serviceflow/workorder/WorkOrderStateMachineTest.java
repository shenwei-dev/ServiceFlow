package com.serviceflow.workorder;

import com.serviceflow.shared.exception.ServiceFlowException;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class WorkOrderStateMachineTest {

    private final WorkOrderStateMachine stateMachine = new WorkOrderStateMachine();

    private static WorkOrderStateMachine.TransitionContext context(
            String permission, String reason, Integer version) {
        return new WorkOrderStateMachine.TransitionContext(
                List.of(permission), true, "P2", reason, version, 1005L, null, false);
    }

    @Test
    void createAndConfirmAreLegal() {
        var ctx = context("service-request:write", null, 0);
        assertThat(stateMachine.validate(null, WorkOrderAction.CREATE, ctx))
                .isEqualTo(WorkOrderStatus.PENDING_TRIAGE);
        assertThat(stateMachine.validate(WorkOrderStatus.PENDING_TRIAGE, WorkOrderAction.CONFIRM, ctx))
                .isEqualTo(WorkOrderStatus.PENDING_ASSIGNMENT);
    }

    @Test
    void cancelIsLegalOnlyBeforeRepair() {
        var ctx = context("work-order:cancel", "客户取消", 1);
        assertThat(stateMachine.validate(WorkOrderStatus.PENDING_ASSIGNMENT, WorkOrderAction.CANCEL, ctx))
                .isEqualTo(WorkOrderStatus.CANCELLED);
        assertThatThrownBy(() -> stateMachine.validate(WorkOrderStatus.REPAIRING, WorkOrderAction.CANCEL, ctx))
                .isInstanceOf(ServiceFlowException.class)
                .hasMessageContaining("非法状态迁移");
        assertThatThrownBy(() -> stateMachine.validate(WorkOrderStatus.CANCELLED, WorkOrderAction.CANCEL, ctx))
                .isInstanceOf(ServiceFlowException.class)
                .hasMessageContaining("非法状态迁移");
        assertThat(stateMachine.isCancellable(WorkOrderStatus.PENDING_TRIAGE)).isTrue();
        assertThat(stateMachine.isCancellable(WorkOrderStatus.CLOSED)).isFalse();
    }

    @Test
    void illegalTransitionsAreRejected() {
        var ctx = context("service-request:write", null, 0);
        assertThatThrownBy(() -> stateMachine.validate(
                WorkOrderStatus.PENDING_ASSIGNMENT, WorkOrderAction.CONFIRM, ctx))
                .isInstanceOf(ServiceFlowException.class)
                .hasMessageContaining("非法状态迁移");
        assertThatThrownBy(() -> stateMachine.validate(
                WorkOrderStatus.PENDING_TRIAGE, WorkOrderAction.CREATE, ctx))
                .isInstanceOf(ServiceFlowException.class)
                .hasMessageContaining("非法状态迁移");
    }

    @Test
    void missingReasonPermissionOrVersionIsRejected() {
        assertThatThrownBy(() -> stateMachine.validate(WorkOrderStatus.PENDING_ASSIGNMENT,
                WorkOrderAction.CANCEL, context("work-order:cancel", "  ", 1)))
                .isInstanceOf(ServiceFlowException.class)
                .hasMessageContaining("非法状态迁移");
        assertThatThrownBy(() -> stateMachine.validate(WorkOrderStatus.PENDING_ASSIGNMENT,
                WorkOrderAction.CANCEL, context("service-request:write", "原因", 1)))
                .isInstanceOf(ServiceFlowException.class)
                .hasMessageContaining("work-order:cancel");
        assertThatThrownBy(() -> stateMachine.validate(null, WorkOrderAction.CREATE,
                context("service-request:write", null, null)))
                .isInstanceOf(ServiceFlowException.class)
                .hasMessageContaining("版本号");
    }

    @Test
    void engineerOwnershipIsCheckedWhenActionRequiresIt() {
        var owned = new WorkOrderStateMachine.TransitionContext(
                List.of("service-request:write"), true, "P2", null, 1,
                1005L, 1005L, true);
        assertThat(stateMachine.validate(null, WorkOrderAction.CREATE, owned))
                .isEqualTo(WorkOrderStatus.PENDING_TRIAGE);

        var notOwned = new WorkOrderStateMachine.TransitionContext(
                List.of("service-request:write"), true, "P2", null, 1,
                1005L, 1006L, true);
        assertThatThrownBy(() -> stateMachine.validate(
                null, WorkOrderAction.CREATE, notOwned))
                .isInstanceOf(ServiceFlowException.class)
                .hasMessageContaining("主责工程师");
    }

    @Test
    void dispatchAcceptRejectAndReassignTransitionsAreLegal() {
        var dispatch = context("work-order:dispatch", null, 1);
        assertThat(stateMachine.validate(WorkOrderStatus.PENDING_ASSIGNMENT,
                WorkOrderAction.DISPATCH, dispatch)).isEqualTo(WorkOrderStatus.ASSIGNED);

        var engineer = new WorkOrderStateMachine.TransitionContext(
                List.of("work-order:repair"), true, null, null, 2,
                1006L, 1006L, true);
        assertThat(stateMachine.validate(WorkOrderStatus.ASSIGNED, WorkOrderAction.ACCEPT, engineer))
                .isEqualTo(WorkOrderStatus.ACCEPTED);
        assertThat(stateMachine.validate(WorkOrderStatus.ASSIGNED, WorkOrderAction.REJECT, engineer))
                .isEqualTo(WorkOrderStatus.PENDING_ASSIGNMENT);

        assertThat(stateMachine.validate(WorkOrderStatus.ASSIGNED,
                WorkOrderAction.REASSIGN, dispatch)).isEqualTo(WorkOrderStatus.ASSIGNED);
        assertThat(stateMachine.validate(WorkOrderStatus.ACCEPTED,
                WorkOrderAction.REASSIGN, dispatch)).isEqualTo(WorkOrderStatus.ASSIGNED);
    }

    @Test
    void dispatchAndReassignIllegalStatesAreRejected() {
        var dispatch = context("work-order:dispatch", null, 1);
        assertThatThrownBy(() -> stateMachine.validate(WorkOrderStatus.ASSIGNED,
                WorkOrderAction.DISPATCH, dispatch))
                .isInstanceOf(ServiceFlowException.class)
                .hasMessageContaining("非法状态迁移");
        assertThatThrownBy(() -> stateMachine.validate(WorkOrderStatus.PENDING_ASSIGNMENT,
                WorkOrderAction.REASSIGN, dispatch))
                .isInstanceOf(ServiceFlowException.class)
                .hasMessageContaining("非法状态迁移");
    }
}
