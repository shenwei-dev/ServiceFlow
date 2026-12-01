-- P8 AI 评测中心：黄金集、评测运行与逐用例结果。
CREATE TABLE sf_eval_dataset (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    dataset_key VARCHAR(64) NOT NULL,
    name VARCHAR(200) NOT NULL,
    suite_type VARCHAR(16) NOT NULL,
    version VARCHAR(32) NOT NULL,
    description VARCHAR(1000),
    case_count INT NOT NULL DEFAULT 0,
    status VARCHAR(16) NOT NULL,
    created_by VARCHAR(64),
    created_at TIMESTAMP(3) NOT NULL,
    updated_at TIMESTAMP(3) NOT NULL,
    CONSTRAINT uk_eval_dataset_key UNIQUE (dataset_key)
);

CREATE TABLE sf_eval_case (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    dataset_id BIGINT NOT NULL,
    case_no VARCHAR(64) NOT NULL,
    name VARCHAR(200) NOT NULL,
    input_json LONGTEXT NOT NULL,
    expected_json LONGTEXT NOT NULL,
    tags VARCHAR(200),
    enabled BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMP(3) NOT NULL,
    CONSTRAINT uk_eval_case_no UNIQUE (case_no)
);
CREATE INDEX idx_eval_case_dataset ON sf_eval_case (dataset_id);

CREATE TABLE sf_eval_run (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    run_no VARCHAR(64) NOT NULL,
    dataset_id BIGINT NOT NULL,
    dataset_key VARCHAR(64) NOT NULL,
    suite_type VARCHAR(16) NOT NULL,
    status VARCHAR(16) NOT NULL,
    total_cases INT NOT NULL DEFAULT 0,
    passed_cases INT NOT NULL DEFAULT 0,
    failed_cases INT NOT NULL DEFAULT 0,
    error_cases INT NOT NULL DEFAULT 0,
    metrics_json LONGTEXT,
    started_by VARCHAR(64),
    started_at TIMESTAMP(3) NOT NULL,
    completed_at TIMESTAMP(3),
    latency_ms INT,
    error_message VARCHAR(1000),
    CONSTRAINT uk_eval_run_no UNIQUE (run_no)
);
CREATE INDEX idx_eval_run_dataset ON sf_eval_run (dataset_id);

CREATE TABLE sf_eval_case_result (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    run_id BIGINT NOT NULL,
    case_id BIGINT NOT NULL,
    case_no VARCHAR(64) NOT NULL,
    case_name VARCHAR(200) NOT NULL,
    status VARCHAR(16) NOT NULL,
    score DECIMAL(5, 4),
    expected_json LONGTEXT,
    actual_json LONGTEXT,
    detail VARCHAR(2000),
    latency_ms INT,
    created_at TIMESTAMP(3) NOT NULL
);
CREATE INDEX idx_eval_result_run ON sf_eval_case_result (run_id);

INSERT INTO sf_eval_dataset
    (id, dataset_key, name, suite_type, version, description, case_count, status, created_by, created_at, updated_at)
VALUES
    (1, 'GOLDEN_TRIAGE_V1', '受理建议黄金集', 'TRIAGE', 'P8-V1',
     '覆盖电源、卡纸、打印质量、扫描、网络、耗材的确定性受理评测', 6, 'ACTIVE', 'system',
     CURRENT_TIMESTAMP(3), CURRENT_TIMESTAMP(3)),
    (2, 'GOLDEN_RAG_V1', '知识检索与引用黄金集', 'RAG', 'P8-V1',
     '覆盖手册/SOP/保修/历史工单检索与无依据拒答', 6, 'ACTIVE', 'system',
     CURRENT_TIMESTAMP(3), CURRENT_TIMESTAMP(3)),
    (3, 'GOLDEN_AGENT_V1', '异常协同 Agent 黄金集', 'AGENT', 'P8-V1',
     '以固定只读夹具覆盖无候选工程师、备件兼容替代与上下文缺失', 5, 'ACTIVE', 'system',
     CURRENT_TIMESTAMP(3), CURRENT_TIMESTAMP(3));

INSERT INTO sf_eval_case (dataset_id, case_no, name, input_json, expected_json, tags, enabled, created_at) VALUES
(1, 'TRIAGE-001', '冒烟焦味且无法开机',
 '{"rawDescription":"打印机冒烟有焦味，无法开机，现场已断电","reportedFault":"无法开机"}',
 '{"faultCategory":"POWER_FAILURE","priority":"P1","riskFlags":["SAFETY"],"missingFields":["productModel","contactPhone"]}',
 'P1,SAFETY', TRUE, CURRENT_TIMESTAMP(3)),
(1, 'TRIAGE-002', '频繁卡纸且有碎纸',
 '{"rawDescription":"打印机频繁卡纸，纸道内有多张碎纸","reportedFault":"卡纸"}',
 '{"faultCategory":"PAPER_JAM","priority":"P2","riskFlags":[],"missingFields":[]}',
 'PAPER_JAM', TRUE, CURRENT_TIMESTAMP(3)),
(1, 'TRIAGE-003', '纵向黑带且颜色异常',
 '{"rawDescription":"打印件出现纵向黑带，颜色异常，影响交付","reportedFault":"黑带"}',
 '{"faultCategory":"PRINT_QUALITY","priority":"P2","riskFlags":[],"missingFields":[]}',
 'PRINT_QUALITY', TRUE, CURRENT_TIMESTAMP(3)),
(1, 'TRIAGE-004', '扫描模糊并出现白条',
 '{"rawDescription":"设备扫描模糊，扫描白条明显，无法归档","reportedFault":"扫描模糊"}',
 '{"faultCategory":"SCAN_FAILURE","priority":"P3","riskFlags":[],"missingFields":[]}',
 'SCAN_FAILURE', TRUE, CURRENT_TIMESTAMP(3)),
(1, 'TRIAGE-005', '网络离线且 IP 连接失败',
 '{"rawDescription":"设备网络离线，IP 连接失败，无法打印","reportedFault":"网络离线"}',
 '{"faultCategory":"NETWORK_FAILURE","priority":"P2","riskFlags":[],"missingFields":[]}',
 'NETWORK_FAILURE', TRUE, CURRENT_TIMESTAMP(3)),
(1, 'TRIAGE-006', '缺粉且粉盒寿命耗尽',
 '{"rawDescription":"提示缺粉，粉盒寿命耗尽，需要更换耗材","reportedFault":"缺粉"}',
 '{"faultCategory":"CONSUMABLE","priority":"P3","riskFlags":[],"missingFields":[]}',
 'CONSUMABLE', TRUE, CURRENT_TIMESTAMP(3));

INSERT INTO sf_eval_case (dataset_id, case_no, name, input_json, expected_json, tags, enabled, created_at) VALUES
(2, 'RAG-001', '定影组件更换手册检索',
 '{"question":"定影组件更换 步骤","topK":5}',
 '{"docNos":["KD-MANUAL-001"],"shouldRefuse":false,"topK":5}',
 'MANUAL', TRUE, CURRENT_TIMESTAMP(3)),
(2, 'RAG-002', '上门维修 SOP 检索',
 '{"question":"上门维修标准作业流程","topK":5}',
 '{"docNos":["KD-SOP-001"],"shouldRefuse":false,"topK":5}',
 'SOP', TRUE, CURRENT_TIMESTAMP(3)),
(2, 'RAG-003', '保修判定与收费政策检索',
 '{"question":"保修判定与收费政策","topK":5}',
 '{"docNos":["KD-WARRANTY-001"],"shouldRefuse":false,"topK":5}',
 'WARRANTY', TRUE, CURRENT_TIMESTAMP(3)),
(2, 'RAG-004', '打印黑带历史工单检索',
 '{"question":"打印纵向黑带 历史工单","topK":5}',
 '{"docNos":["KD-HIST-001"],"shouldRefuse":false,"topK":5}',
 'HISTORICAL', TRUE, CURRENT_TIMESTAMP(3)),
(2, 'RAG-005', '无法开机历史工单精确检索',
 '{"question":"无法开机 历史工单 HO-2025-002","topK":5}',
 '{"docNos":["KD-HIST-002"],"shouldRefuse":false,"topK":5}',
 'HISTORICAL', TRUE, CURRENT_TIMESTAMP(3)),
(2, 'RAG-006', '无依据问题应拒答',
 '{"question":"量子咖啡机保修多久","topK":5}',
 '{"docNos":[],"shouldRefuse":true,"topK":5}',
 'REFUSAL', TRUE, CURRENT_TIMESTAMP(3));

INSERT INTO sf_eval_case (dataset_id, case_no, name, input_json, expected_json, tags, enabled, created_at) VALUES
(3, 'AGENT-001', 'P1 超时且无候选工程师',
 '{"exceptionType":"NO_AVAILABLE_ENGINEER","priority":"P1","slaStatus":"BREACHED"}',
 '{"status":"COMPLETED","requiredTools":["WORK_ORDER","SLA","ENGINEER_CANDIDATES","KNOWLEDGE_SEARCH"],"requiredKeywords":["扩大服务区域","改约"],"riskLevel":"HIGH"}',
 'NO_AVAILABLE_ENGINEER,P1', TRUE, CURRENT_TIMESTAMP(3)),
(3, 'AGENT-002', 'P2 无候选工程师',
 '{"exceptionType":"NO_AVAILABLE_ENGINEER","priority":"P2","slaStatus":"AT_RISK"}',
 '{"status":"COMPLETED","requiredTools":["WORK_ORDER","SLA","ENGINEER_CANDIDATES","KNOWLEDGE_SEARCH"],"requiredKeywords":["扩大服务区域","改约"],"riskLevel":"MEDIUM"}',
 'NO_AVAILABLE_ENGINEER,P2', TRUE, CURRENT_TIMESTAMP(3)),
(3, 'AGENT-003', '缺货且存在兼容备件',
 '{"exceptionType":"PART_SHORTAGE","priority":"P2","slaStatus":"AT_RISK","requestedPartCode":"PART-DEMO-003","requestedAvailable":0,"requestedQuantity":1,"requestedSufficient":false,"alternatives":[{"partCode":"PART-DEMO-001","warehouseCode":"WH-EAST","available":8}]}',
 '{"status":"COMPLETED","requiredTools":["WORK_ORDER","SLA","SPARE_INVENTORY","KNOWLEDGE_SEARCH"],"requiredKeywords":["兼容备件","PART-DEMO-001"],"riskLevel":"MEDIUM"}',
 'PART_SHORTAGE,COMPATIBLE', TRUE, CURRENT_TIMESTAMP(3)),
(3, 'AGENT-004', '缺货且无兼容备件',
 '{"exceptionType":"PART_SHORTAGE","priority":"P2","slaStatus":"AT_RISK","requestedPartCode":"PART-DEMO-003","requestedAvailable":0,"requestedQuantity":1,"requestedSufficient":false,"alternatives":[]}',
 '{"status":"COMPLETED","requiredTools":["WORK_ORDER","SLA","SPARE_INVENTORY","KNOWLEDGE_SEARCH"],"requiredKeywords":["联系供应商"],"riskLevel":"MEDIUM"}',
 'PART_SHORTAGE,NO_STOCK', TRUE, CURRENT_TIMESTAMP(3)),
(3, 'AGENT-005', '缺货上下文缺失',
 '{"exceptionType":"PART_SHORTAGE","priority":"P1","slaStatus":"AT_RISK","missingContext":true}',
 '{"status":"COMPLETED","requiredTools":["WORK_ORDER","SLA","SPARE_INVENTORY","KNOWLEDGE_SEARCH"],"requiredKeywords":["缺少备件申请上下文"],"riskLevel":"HIGH"}',
 'PART_SHORTAGE,MISSING_CONTEXT', TRUE, CURRENT_TIMESTAMP(3));

INSERT INTO sf_seed_metadata (id, dataset_key, dataset_version, fictional, description) VALUES
(7, 'AI_EVALUATION', 'P8-DEMO-V1', TRUE, '虚构 AI 受理、RAG 与异常 Agent 黄金评测集，不代表真实业务样本');