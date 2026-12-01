-- P4：维修记录、备件预占/流水、报价与审批、验收、模拟结算。
-- 金额与库存由 Java 确定性计算，不使用模型推断；数据均为虚构演示用途。
-- InnoDB/UTF8MB4 由 MySQL 服务端启动参数保证；H2 LEGACY 模式可重复测试。

CREATE TABLE sf_repair_record (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    work_order_id BIGINT NOT NULL,
    engineer_id BIGINT,
    diagnosis_note VARCHAR(2000),
    cause_category VARCHAR(64),
    cause_note VARCHAR(2000),
    repair_action VARCHAR(2000),
    repair_result VARCHAR(2000),
    used_parts BOOLEAN NOT NULL,
    started_at TIMESTAMP(3) NOT NULL,
    completed_at TIMESTAMP(3),
    confirmed_by VARCHAR(64),
    created_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3)
);
CREATE INDEX idx_sf_repair_record_work_order ON sf_repair_record (work_order_id);

CREATE TABLE sf_part_reservation (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    request_no VARCHAR(48) NOT NULL,
    idempotency_key VARCHAR(128) NOT NULL,
    work_order_id BIGINT NOT NULL,
    spare_part_id BIGINT NOT NULL,
    warehouse_code VARCHAR(32) NOT NULL,
    quantity INT NOT NULL,
    status VARCHAR(32) NOT NULL,
    reason VARCHAR(500),
    expires_at TIMESTAMP(3),
    created_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    CONSTRAINT uk_sf_part_reservation_no UNIQUE (request_no),
    CONSTRAINT uk_sf_part_reservation_idem UNIQUE (idempotency_key)
);
CREATE INDEX idx_sf_part_reservation_work_order ON sf_part_reservation (work_order_id);

CREATE TABLE sf_inventory_movement (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    business_no VARCHAR(64) NOT NULL,
    work_order_id BIGINT NOT NULL,
    spare_part_id BIGINT NOT NULL,
    warehouse_code VARCHAR(32) NOT NULL,
    movement_type VARCHAR(32) NOT NULL,
    quantity_delta INT NOT NULL,
    on_hand_before INT NOT NULL,
    on_hand_after INT NOT NULL,
    reserved_before INT NOT NULL,
    reserved_after INT NOT NULL,
    operator VARCHAR(64) NOT NULL,
    created_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3)
);
CREATE INDEX idx_sf_inventory_movement_work_order ON sf_inventory_movement (work_order_id);

CREATE TABLE sf_quote (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    quote_no VARCHAR(48) NOT NULL,
    work_order_id BIGINT NOT NULL,
    version INT NOT NULL,
    parts_amount DECIMAL(18, 2) NOT NULL,
    labor_amount DECIMAL(18, 2) NOT NULL,
    other_amount DECIMAL(18, 2) NOT NULL,
    total_amount DECIMAL(18, 2) NOT NULL,
    discount_amount DECIMAL(18, 2) NOT NULL,
    payable_amount DECIMAL(18, 2) NOT NULL,
    warranty_status VARCHAR(32) NOT NULL,
    status VARCHAR(32) NOT NULL,
    effective_flag BOOLEAN NOT NULL,
    submitted_by VARCHAR(64),
    created_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    CONSTRAINT uk_sf_quote_no UNIQUE (quote_no),
    CONSTRAINT uk_sf_quote_version UNIQUE (work_order_id, version)
);
CREATE INDEX idx_sf_quote_work_order ON sf_quote (work_order_id);

CREATE TABLE sf_quote_item (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    quote_id BIGINT NOT NULL,
    item_type VARCHAR(32) NOT NULL,
    source_ref VARCHAR(128),
    quantity INT NOT NULL,
    unit_price DECIMAL(18, 2) NOT NULL,
    amount DECIMAL(18, 2) NOT NULL,
    description VARCHAR(500)
);
CREATE INDEX idx_sf_quote_item_quote ON sf_quote_item (quote_id);

CREATE TABLE sf_business_approval (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    approval_no VARCHAR(48) NOT NULL,
    business_type VARCHAR(32) NOT NULL,
    business_id BIGINT NOT NULL,
    business_no VARCHAR(64) NOT NULL,
    quote_version INT,
    process_instance_id VARCHAR(64),
    current_task_id VARCHAR(64),
    status VARCHAR(32) NOT NULL,
    submitted_by VARCHAR(64) NOT NULL,
    decided_by VARCHAR(64),
    comment VARCHAR(1000),
    created_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    CONSTRAINT uk_sf_business_approval_no UNIQUE (approval_no)
);
CREATE INDEX idx_sf_business_approval_task ON sf_business_approval (current_task_id);

CREATE TABLE sf_approval_history (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    approval_id BIGINT NOT NULL,
    action VARCHAR(32) NOT NULL,
    action_by VARCHAR(64) NOT NULL,
    comment VARCHAR(1000),
    quote_version INT,
    created_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3)
);
CREATE INDEX idx_sf_approval_history_approval ON sf_approval_history (approval_id);

CREATE TABLE sf_approval_callback (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    callback_key VARCHAR(160) NOT NULL,
    approval_id BIGINT NOT NULL,
    task_id VARCHAR(64) NOT NULL,
    action VARCHAR(32) NOT NULL,
    status VARCHAR(32) NOT NULL,
    retry_count INT NOT NULL DEFAULT 0,
    last_error VARCHAR(1000),
    created_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    CONSTRAINT uk_sf_approval_callback_key UNIQUE (callback_key)
);

CREATE TABLE sf_approval_threshold (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    min_amount DECIMAL(18, 2) NOT NULL,
    approver_role VARCHAR(64) NOT NULL,
    description VARCHAR(500) NOT NULL,
    status VARCHAR(32) NOT NULL,
    CONSTRAINT uk_sf_approval_threshold_amount UNIQUE (min_amount)
);

CREATE TABLE sf_acceptance (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    work_order_id BIGINT NOT NULL,
    attempt_no INT NOT NULL,
    repair_record_id BIGINT,
    result VARCHAR(32) NOT NULL,
    accepted_by VARCHAR(64) NOT NULL,
    customer_note VARCHAR(1000),
    reject_reason VARCHAR(1000),
    accepted_at TIMESTAMP(3) NOT NULL,
    created_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    CONSTRAINT uk_sf_acceptance_attempt UNIQUE (work_order_id, attempt_no)
);
CREATE INDEX idx_sf_acceptance_work_order ON sf_acceptance (work_order_id);

CREATE TABLE sf_settlement (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    settlement_no VARCHAR(48) NOT NULL,
    work_order_id BIGINT NOT NULL,
    quote_id BIGINT,
    quote_version INT,
    receivable_amount DECIMAL(18, 2) NOT NULL,
    discount_amount DECIMAL(18, 2) NOT NULL,
    received_amount DECIMAL(18, 2) NOT NULL,
    simulated_payment_no VARCHAR(64) NOT NULL,
    status VARCHAR(32) NOT NULL,
    idempotency_key VARCHAR(128) NOT NULL,
    created_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    CONSTRAINT uk_sf_settlement_no UNIQUE (settlement_no),
    CONSTRAINT uk_sf_settlement_work_order UNIQUE (work_order_id),
    CONSTRAINT uk_sf_settlement_idem UNIQUE (idempotency_key)
);

-- P4 新增权限：关闭工单与模拟结算。
INSERT INTO sf_permission (id, code, description) VALUES
(25, 'work-order:close', '关闭已完成工单'),
(26, 'settlement:run', '执行模拟结算');

INSERT INTO sf_role_permission (role_id, permission_id) VALUES
(1, 25), (5, 25), (6, 25),
(5, 26), (6, 26);

-- 虚构报价审批金额档位（文档 5.7 / 25.1 的 3 个档位，配置化不散落在代码中）。
INSERT INTO sf_approval_threshold (id, min_amount, approver_role, description, status) VALUES
(1, 0.00, 'SERVICE_MANAGER', '虚构档位：小额报价由服务主管审批', 'ACTIVE'),
(2, 1000.00, 'SERVICE_MANAGER', '虚构档位：中额报价由服务主管审批', 'ACTIVE'),
(3, 5000.00, 'SERVICE_MANAGER', '虚构档位：高额报价由服务主管审批（可选高级审批后续增加）', 'ACTIVE');

INSERT INTO sf_seed_metadata (id, dataset_key, dataset_version, fictional, description) VALUES
(5, 'APPROVAL_POLICY', 'P4-DEMO-V1', TRUE, '虚构报价审批金额档位演示数据，不代表真实企业财务政策');
