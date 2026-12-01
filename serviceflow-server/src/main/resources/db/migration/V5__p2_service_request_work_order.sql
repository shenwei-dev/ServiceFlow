-- P2：报修受理、工单状态机、状态历史、业务编号、保修政策与特殊服务合同。
-- 全部政策/合同数据为虚构演示数据，不代表任何真实企业政策。
-- DDL 保持 H2 MySQL 兼容模式可执行；InnoDB/UTF8MB4 由 MySQL 服务端参数保证。

-- 业务编号使用数据库自增行生成，不依赖「查询最大值再加一」（文档 5.1）。
CREATE TABLE sf_business_number (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    biz_type VARCHAR(16) NOT NULL,
    biz_date CHAR(8) NOT NULL,
    created_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3)
);

CREATE TABLE sf_service_request (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    request_no VARCHAR(32) NOT NULL,
    customer_id BIGINT NOT NULL,
    customer_product_id BIGINT NOT NULL,
    region_code VARCHAR(32) NOT NULL,
    raw_description VARCHAR(2000) NOT NULL,
    contact_snapshot_json VARCHAR(4000) NOT NULL,
    reported_fault VARCHAR(500) NOT NULL,
    fault_category VARCHAR(64),
    source VARCHAR(32) NOT NULL,
    priority_suggested VARCHAR(8),
    priority_confirmed VARCHAR(8),
    status VARCHAR(32) NOT NULL,
    created_by VARCHAR(64) NOT NULL,
    confirmed_by VARCHAR(64),
    submitted_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    confirmed_at TIMESTAMP(3),
    created_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    CONSTRAINT uk_sf_service_request_no UNIQUE (request_no)
);

CREATE INDEX idx_sf_service_request_customer ON sf_service_request (customer_id);
CREATE INDEX idx_sf_service_request_status ON sf_service_request (status);
CREATE INDEX idx_sf_service_request_region ON sf_service_request (region_code);

CREATE TABLE sf_work_order (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    work_order_no VARCHAR(32) NOT NULL,
    service_request_id BIGINT NOT NULL,
    customer_id BIGINT NOT NULL,
    customer_product_id BIGINT NOT NULL,
    customer_snapshot_json VARCHAR(4000) NOT NULL,
    product_snapshot_json VARCHAR(4000) NOT NULL,
    contact_snapshot_json VARCHAR(4000) NOT NULL,
    fault_category VARCHAR(64) NOT NULL,
    fault_description VARCHAR(2000) NOT NULL,
    priority VARCHAR(8) NOT NULL,
    status VARCHAR(32) NOT NULL,
    warranty_status VARCHAR(32) NOT NULL,
    warranty_basis VARCHAR(500),
    current_engineer_id BIGINT,
    region_code VARCHAR(32) NOT NULL,
    parent_work_order_id BIGINT,
    rework_count INT NOT NULL DEFAULT 0,
    exception_flags VARCHAR(255) NOT NULL DEFAULT '',
    submitted_at TIMESTAMP(3) NOT NULL,
    first_responded_at TIMESTAMP(3),
    repair_completed_at TIMESTAMP(3),
    closed_at TIMESTAMP(3),
    cancelled_at TIMESTAMP(3),
    cancel_reason VARCHAR(500),
    version INT NOT NULL DEFAULT 0,
    created_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    CONSTRAINT uk_sf_work_order_no UNIQUE (work_order_no),
    CONSTRAINT uk_sf_work_order_request UNIQUE (service_request_id)
);

CREATE INDEX idx_sf_work_order_status_priority ON sf_work_order (status, priority, created_at);
CREATE INDEX idx_sf_work_order_engineer ON sf_work_order (current_engineer_id);
CREATE INDEX idx_sf_work_order_product ON sf_work_order (customer_product_id);
CREATE INDEX idx_sf_work_order_region ON sf_work_order (region_code);

CREATE TABLE sf_work_order_status_history (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    work_order_id BIGINT NOT NULL,
    from_status VARCHAR(32),
    to_status VARCHAR(32) NOT NULL,
    action VARCHAR(64) NOT NULL,
    reason VARCHAR(500),
    operator VARCHAR(64) NOT NULL,
    related_id VARCHAR(64),
    trace_id VARCHAR(64),
    created_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3)
);

CREATE INDEX idx_sf_work_order_history ON sf_work_order_status_history (work_order_id, created_at);

CREATE TABLE sf_warranty_exclusion (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    product_category VARCHAR(64) NOT NULL,
    fault_category VARCHAR(64) NOT NULL,
    effective_from DATE NOT NULL,
    effective_to DATE,
    status VARCHAR(32) NOT NULL,
    description VARCHAR(500) NOT NULL,
    CONSTRAINT uk_sf_warranty_exclusion UNIQUE (product_category, fault_category, effective_from)
);

CREATE TABLE sf_service_contract (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    customer_product_id BIGINT NOT NULL,
    contract_no VARCHAR(64) NOT NULL,
    coverage_start DATE NOT NULL,
    coverage_end DATE NOT NULL,
    coverage_type VARCHAR(32) NOT NULL,
    status VARCHAR(32) NOT NULL,
    description VARCHAR(500) NOT NULL,
    CONSTRAINT uk_sf_service_contract_no UNIQUE (contract_no)
);

-- P2 新增受控权限：取消工单需独立权限，不能仅靠前端隐藏按钮。
INSERT INTO sf_permission (id, code, description) VALUES
(23, 'work-order:cancel', '取消工单');

INSERT INTO sf_role_permission (role_id, permission_id) VALUES
(1, 23), (2, 23), (5, 23), (6, 23);

-- 虚构保修排除项：命中时故障不属于标准保修范围（文档 5.3 第 5 步）。
INSERT INTO sf_warranty_exclusion
    (id, product_category, fault_category, effective_from, effective_to, status, description) VALUES
(1, '*', 'MECHANICAL_DAMAGE', '2024-01-01', NULL, 'ACTIVE', '虚构政策：外力或人为损坏不在标准保修范围'),
(2, 'PRINTER', 'CONSUMABLE', '2024-01-01', NULL, 'ACTIVE', '虚构政策：打印耗材不在标准保修范围'),
(3, 'COPIER', 'CONSUMABLE', '2024-01-01', NULL, 'ACTIVE', '虚构政策：复印耗材不在标准保修范围');

-- 虚构特殊服务合同：有效期内覆盖的产品按保修范围内处理（文档 5.3 第 4 步）。
INSERT INTO sf_service_contract
    (id, customer_product_id, contract_no, coverage_start, coverage_end, coverage_type, status, description) VALUES
(1, 4003, 'SC-DEMO-001', '2024-01-01', '2030-12-31', 'EXTENDED_SERVICE', 'ACTIVE', '虚构合同：客户产品 4003 含延保服务'),
(2, 4005, 'SC-DEMO-002', '2024-01-01', '2025-12-31', 'EXTENDED_SERVICE', 'ACTIVE', '虚构合同：客户产品 4005 合同已到期，用于边界测试');

INSERT INTO sf_seed_metadata (id, dataset_key, dataset_version, fictional, description) VALUES
(3, 'WARRANTY_POLICY', 'P2-DEMO-V1', TRUE, '虚构保修排除项与特殊服务合同演示数据，不代表真实政策');
