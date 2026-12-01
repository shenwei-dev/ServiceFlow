-- P7 异常协同 Agent：有界只读调查、步骤审计、人工确认与关闭。
-- 所有数据均为本地演示用途，不对应任何真实企业或真实人员。

ALTER TABLE sf_exception_case ADD COLUMN context_json TEXT NULL;
ALTER TABLE sf_exception_case ADD COLUMN acknowledged_at TIMESTAMP(3) NULL;
ALTER TABLE sf_exception_case ADD COLUMN acknowledged_by VARCHAR(64) NULL;
ALTER TABLE sf_exception_case ADD COLUMN closed_at TIMESTAMP(3) NULL;
ALTER TABLE sf_exception_case ADD COLUMN closed_by VARCHAR(64) NULL;

CREATE TABLE sf_agent_run (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    run_no VARCHAR(48) NOT NULL,
    exception_case_id BIGINT NOT NULL,
    work_order_id BIGINT NOT NULL,
    status VARCHAR(32) NOT NULL,
    step_count INT NOT NULL DEFAULT 0,
    max_steps INT NOT NULL,
    conclusion TEXT,
    recommendation TEXT,
    recommended_actions_json TEXT,
    missing_information_json TEXT,
    knowledge_refs_json TEXT,
    confidence DECIMAL(5, 4),
    risk_level VARCHAR(16),
    model VARCHAR(96),
    error_message VARCHAR(1000),
    started_at TIMESTAMP(3) NOT NULL,
    finished_at TIMESTAMP(3),
    created_by VARCHAR(64) NOT NULL,
    created_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    CONSTRAINT uk_sf_agent_run_no UNIQUE (run_no)
);

CREATE INDEX idx_sf_agent_run_case ON sf_agent_run (exception_case_id);
CREATE INDEX idx_sf_agent_run_work_order ON sf_agent_run (work_order_id);

CREATE TABLE sf_agent_step (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    run_id BIGINT NOT NULL,
    step_no INT NOT NULL,
    tool_name VARCHAR(64) NOT NULL,
    status VARCHAR(32) NOT NULL,
    input_json TEXT,
    output_json LONGTEXT,
    summary VARCHAR(1000),
    latency_ms INT NOT NULL DEFAULT 0,
    created_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    CONSTRAINT uk_sf_agent_step_no UNIQUE (run_id, step_no)
);

CREATE INDEX idx_sf_agent_step_run ON sf_agent_step (run_id);

-- P7 新增异常人工处置权限；Agent 启动继续复用 P1 的 agent:run。
INSERT INTO sf_permission (id, code, description) VALUES
(29, 'exception:manage', '确认、协同处置与关闭异常案例');

INSERT INTO sf_role_permission (role_id, permission_id) VALUES
(5, 29), (6, 29);