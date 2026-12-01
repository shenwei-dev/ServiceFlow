-- P6：AI 受理建议、工单总结与客户沟通草稿审计。
-- AI 只产生建议/草稿，不直接修改工单状态、报价、备件或验收结果。

CREATE TABLE sf_ai_analysis (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    analysis_no VARCHAR(48) NOT NULL,
    analysis_type VARCHAR(32) NOT NULL,
    service_request_id BIGINT,
    work_order_id BIGINT,
    input_hash CHAR(64) NOT NULL,
    source VARCHAR(16) NOT NULL,
    status VARCHAR(16) NOT NULL,
    model VARCHAR(96),
    confidence DECIMAL(5, 4),
    summary TEXT,
    suggested_fault_category VARCHAR(32),
    suggested_priority VARCHAR(8),
    missing_fields_json TEXT,
    risk_flags_json TEXT,
    knowledge_refs_json TEXT,
    customer_reply TEXT,
    output_json LONGTEXT,
    latency_ms INT NOT NULL,
    error_message VARCHAR(1000),
    created_by VARCHAR(64) NOT NULL,
    created_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    CONSTRAINT uk_sf_ai_analysis_no UNIQUE (analysis_no)
);
CREATE INDEX idx_sf_ai_analysis_type ON sf_ai_analysis (analysis_type, created_at);
CREATE INDEX idx_sf_ai_analysis_request ON sf_ai_analysis (service_request_id);
CREATE INDEX idx_sf_ai_analysis_work_order ON sf_ai_analysis (work_order_id);