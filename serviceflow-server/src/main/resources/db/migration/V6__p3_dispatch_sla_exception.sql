-- P3：派单记录、SLA 政策/实例/事件、异常案例与 SLA 管理权限。
-- 政策数据为虚构演示数据；DDL 保持 H2 MySQL 兼容模式可执行。
-- InnoDB/UTF8MB4 由 MySQL 服务端参数统一保证。

CREATE TABLE sf_assignment (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    work_order_id BIGINT NOT NULL,
    engineer_id BIGINT NOT NULL,
    dispatch_mode VARCHAR(32) NOT NULL,
    candidate_snapshot_json VARCHAR(4000) NOT NULL,
    dispatched_by VARCHAR(64) NOT NULL,
    status VARCHAR(32) NOT NULL,
    reject_reason VARCHAR(500),
    started_at TIMESTAMP(3) NOT NULL,
    ended_at TIMESTAMP(3),
    created_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3)
);

CREATE INDEX idx_sf_assignment_work_order ON sf_assignment (work_order_id);
CREATE INDEX idx_sf_assignment_engineer ON sf_assignment (engineer_id);

CREATE TABLE sf_sla_policy (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    priority VARCHAR(8) NOT NULL,
    response_minutes INT NOT NULL,
    resolution_minutes INT NOT NULL,
    allow_pause_on_parts BOOLEAN NOT NULL,
    allow_pause_on_customer BOOLEAN NOT NULL,
    max_escalation_level INT NOT NULL,
    status VARCHAR(32) NOT NULL,
    description VARCHAR(500) NOT NULL,
    CONSTRAINT uk_sf_sla_policy_priority UNIQUE (priority)
);

CREATE TABLE sf_sla_instance (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    work_order_id BIGINT NOT NULL,
    priority VARCHAR(8) NOT NULL,
    response_due_at TIMESTAMP(3) NOT NULL,
    resolution_due_at TIMESTAMP(3) NOT NULL,
    first_responded_at TIMESTAMP(3),
    resolved_at TIMESTAMP(3),
    response_status VARCHAR(32) NOT NULL,
    resolution_status VARCHAR(32) NOT NULL,
    paused_duration_seconds BIGINT NOT NULL DEFAULT 0,
    pause_started_at TIMESTAMP(3),
    pause_reason VARCHAR(500),
    pause_type VARCHAR(32),
    last_escalation_level INT NOT NULL DEFAULT 0,
    last_notified_at TIMESTAMP(3),
    version INT NOT NULL DEFAULT 0,
    created_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    CONSTRAINT uk_sf_sla_instance_work_order UNIQUE (work_order_id)
);

CREATE INDEX idx_sf_sla_instance_due ON sf_sla_instance (response_due_at, resolution_due_at);

CREATE TABLE sf_sla_event (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    work_order_id BIGINT NOT NULL,
    event_type VARCHAR(64) NOT NULL,
    reason VARCHAR(500),
    old_due_at TIMESTAMP(3),
    new_due_at TIMESTAMP(3),
    operator VARCHAR(64) NOT NULL,
    event_key VARCHAR(160) NOT NULL,
    created_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    CONSTRAINT uk_sf_sla_event_key UNIQUE (event_key)
);

CREATE INDEX idx_sf_sla_event_work_order ON sf_sla_event (work_order_id);

CREATE TABLE sf_exception_case (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    exception_no VARCHAR(48) NOT NULL,
    work_order_id BIGINT NOT NULL,
    exception_type VARCHAR(64) NOT NULL,
    trigger_reason VARCHAR(1000) NOT NULL,
    status VARCHAR(32) NOT NULL,
    severity VARCHAR(32) NOT NULL,
    agent_run_id BIGINT,
    human_conclusion VARCHAR(1000),
    close_reason VARCHAR(1000),
    created_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    CONSTRAINT uk_sf_exception_case_no UNIQUE (exception_no)
);

CREATE INDEX idx_sf_exception_case_work_order ON sf_exception_case (work_order_id);

-- P3 新增受控权限：SLA 暂停/恢复/扫描需要独立权限。
INSERT INTO sf_permission (id, code, description) VALUES
(24, 'sla:manage', 'SLA 暂停、恢复与超时扫描');

INSERT INTO sf_role_permission (role_id, permission_id) VALUES
(2, 24), (5, 24), (6, 24);

-- 虚构 SLA 优先级政策（文档 5.2 演示默认值，配置化不散落在代码中）。
INSERT INTO sf_sla_policy
    (id, priority, response_minutes, resolution_minutes, allow_pause_on_parts,
     allow_pause_on_customer, max_escalation_level, status, description) VALUES
(1, 'P1', 15, 240, TRUE, TRUE, 3, 'ACTIVE', '虚构政策：P1 响应 15 分钟 / 完成 4 小时'),
(2, 'P2', 120, 1440, TRUE, TRUE, 3, 'ACTIVE', '虚构政策：P2 响应 2 小时 / 完成 24 小时'),
(3, 'P3', 240, 2880, TRUE, TRUE, 3, 'ACTIVE', '虚构政策：P3 响应 4 小时 / 完成 48 小时'),
(4, 'P4', 480, 4320, FALSE, TRUE, 3, 'ACTIVE', '虚构政策：P4 响应 8 小时 / 完成 72 小时，备件等待不暂停');

INSERT INTO sf_seed_metadata (id, dataset_key, dataset_version, fictional, description) VALUES
(4, 'SLA_POLICY', 'P3-DEMO-V1', TRUE, '虚构 SLA 优先级政策演示数据，不代表真实企业服务水平协议');
