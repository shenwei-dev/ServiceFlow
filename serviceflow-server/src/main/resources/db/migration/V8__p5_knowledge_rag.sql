-- P5：知识文档、切片、问答日志与知识库权限。
-- 文档内容为虚构演示资料；向量存储在 pgvector，业务元数据仍在 MySQL。
-- 种子文档以 PENDING 入库，由应用启动时的 KnowledgeBootstrap 真实切片/向量化。

CREATE TABLE sf_knowledge_document (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    doc_no VARCHAR(64) NOT NULL,
    version INT NOT NULL,
    title VARCHAR(300) NOT NULL,
    doc_type VARCHAR(32) NOT NULL,
    source_type VARCHAR(32) NOT NULL,
    content_hash CHAR(64) NOT NULL,
    idempotency_key CHAR(64) NOT NULL,
    content LONGTEXT NOT NULL,
    summary VARCHAR(1000),
    region_code VARCHAR(32),
    category VARCHAR(64),
    product_model_id BIGINT,
    status VARCHAR(32) NOT NULL,
    current_flag BOOLEAN NOT NULL,
    chunk_count INT NOT NULL,
    embedding_model VARCHAR(96) NOT NULL,
    embedding_dimension INT NOT NULL,
    created_by VARCHAR(64) NOT NULL,
    created_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    indexed_at TIMESTAMP(3),
    error_message VARCHAR(1000),
    CONSTRAINT uk_sf_knowledge_doc_version UNIQUE (doc_no, version),
    CONSTRAINT uk_sf_knowledge_doc_idem UNIQUE (idempotency_key)
);
CREATE INDEX idx_sf_knowledge_document_type ON sf_knowledge_document (doc_type, status);
CREATE INDEX idx_sf_knowledge_document_region ON sf_knowledge_document (region_code);

CREATE TABLE sf_knowledge_chunk (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    document_id BIGINT NOT NULL,
    chunk_no INT NOT NULL,
    heading VARCHAR(300),
    content LONGTEXT NOT NULL,
    char_count INT NOT NULL,
    content_hash CHAR(64) NOT NULL,
    start_offset INT NOT NULL,
    end_offset INT NOT NULL,
    created_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    CONSTRAINT uk_sf_knowledge_chunk_no UNIQUE (document_id, chunk_no)
);
CREATE INDEX idx_sf_knowledge_chunk_document ON sf_knowledge_chunk (document_id);

CREATE TABLE sf_knowledge_query_log (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    query_no VARCHAR(48) NOT NULL,
    user_id BIGINT,
    username VARCHAR(64) NOT NULL,
    question VARCHAR(2000) NOT NULL,
    mode VARCHAR(32) NOT NULL,
    answer LONGTEXT,
    citation_count INT NOT NULL,
    top_score DECIMAL(8, 6),
    refused BOOLEAN NOT NULL,
    latency_ms INT NOT NULL,
    document_ids_json VARCHAR(2000),
    created_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    CONSTRAINT uk_sf_knowledge_query_no UNIQUE (query_no)
);
CREATE INDEX idx_sf_knowledge_query_created ON sf_knowledge_query_log (created_at);

-- P5 复用 P1 已定义的 knowledge:write，仅新增读与检索问答权限。
INSERT INTO sf_permission (id, code, description) VALUES
(27, 'knowledge:read', '查看知识文档'),
(28, 'knowledge:search', '检索知识库并进行问答');

INSERT INTO sf_role_permission (role_id, permission_id) VALUES
(1, 27), (2, 27), (3, 27), (4, 27), (5, 27), (6, 27),
(1, 28), (2, 28), (3, 28), (4, 28), (5, 28), (6, 28);

INSERT INTO sf_seed_metadata (id, dataset_key, dataset_version, fictional, description) VALUES
(6, 'KNOWLEDGE_BASE', 'P5-DEMO-V1', TRUE, '虚构维修手册、SOP、保修政策与历史工单知识库演示数据');

INSERT INTO sf_knowledge_document
(doc_no, version, title, doc_type, source_type, content_hash, idempotency_key, content,
 summary, region_code, category, product_model_id, status, current_flag, chunk_count,
 embedding_model, embedding_dimension, created_by)
VALUES
('KD-MANUAL-001', 1, '定影组件更换手册', 'MANUAL', 'TEXT',
 '0000000000000000000000000000000000000000000000000000000000000001',
 '2000000000000000000000000000000000000000000000000000000000000001',
 '# 定影组件更换手册
适用机型：激光打印机与多功能一体机。
故障现象：打印出现纵向黑带、底灰或定影不牢。
原因判断：定影膜磨损、加热辊污染或温控异常。
更换步骤：断电并等待冷却；拆下定影单元；记录线束位置；更换定影组件；复原线束；开机自检并打印测试页。
注意事项：禁止带电插拔；废粉清理后密封；测试页无黑带才算完成。',
 '定影组件更换的标准步骤与安全注意事项', NULL, 'HARDWARE', 3001,
 'PENDING', TRUE, 0, 'PENDING', 0, 'system-seed'),

('KD-SOP-001', 1, '上门维修标准作业流程', 'SOP', 'TEXT',
 '0000000000000000000000000000000000000000000000000000000000000002',
 '2000000000000000000000000000000000000000000000000000000000000002',
 '# 上门维修标准作业流程
接单后三十分钟内联系客户确认地址与故障；到场后核对设备序列号与保修状态；检查前佩戴防静电手环；维修前向客户说明风险和预计费用；更换备件后记录旧件序列号；离场前打印测试页并由客户验收；验收驳回时记录原因并返修。',
 '上门维修的接单、检查、维修、验收与离场规范', NULL, 'PROCESS', NULL,
 'PENDING', TRUE, 0, 'PENDING', 0, 'system-seed'),

('KD-WARRANTY-001', 1, '保修判定与收费政策', 'WARRANTY_POLICY', 'TEXT',
 '0000000000000000000000000000000000000000000000000000000000000003',
 '2000000000000000000000000000000000000000000000000000000000000003',
 '# 保修判定与收费政策
保修期内且属于产品自身质量问题的维修免费；人为损坏、进水、非授权拆机不在保修范围；保修期外按报价审批后的应付金额收费；延保合同以合同起止日期为准；保修争议由服务主管复核。',
 '保修范围、免责情形与收费口径', NULL, 'WARRANTY', NULL,
 'PENDING', TRUE, 0, 'PENDING', 0, 'system-seed'),

('KD-HIST-001', 1, '历史工单 HO-2025-001：打印纵向黑带', 'HISTORICAL_WORK_ORDER', 'TEXT',
 '0000000000000000000000000000000000000000000000000000000000000101',
 '2000000000000000000000000000000000000000000000000000000000000101',
 '# 历史工单 HO-2025-001
产品：激光打印机；区域：CN-EAST；优先级：P2。
故障：打印出现纵向黑带。
原因：定影膜磨损。
处理：更换定影组件并清洁废粉。
结果：测试页正常，客户验收通过。',
 '纵向黑带，定影膜磨损，更换定影组件', 'CN-EAST', 'HARDWARE', 3001,
 'PENDING', TRUE, 0, 'PENDING', 0, 'system-seed'),

('KD-HIST-002', 1, '历史工单 HO-2025-002：无法开机', 'HISTORICAL_WORK_ORDER', 'TEXT',
 '0000000000000000000000000000000000000000000000000000000000000102',
 '2000000000000000000000000000000000000000000000000000000000000102',
 '# 历史工单 HO-2025-002
产品：激光打印机；区域：CN-EAST；优先级：P1。
故障：按下电源键无法开机。
原因：电源板电容鼓包。
处理：更换电源板并检查市电输入。
结果：开机自检通过，客户验收通过。',
 '无法开机，电源板电容鼓包，更换电源板', 'CN-EAST', 'POWER', 3001,
 'PENDING', TRUE, 0, 'PENDING', 0, 'system-seed'),

('KD-HIST-003', 1, '历史工单 HO-2025-003：频繁卡纸', 'HISTORICAL_WORK_ORDER', 'TEXT',
 '0000000000000000000000000000000000000000000000000000000000000103',
 '2000000000000000000000000000000000000000000000000000000000000103',
 '# 历史工单 HO-2025-003
产品：激光打印机；区域：CN-NORTH；优先级：P2。
故障：进纸时频繁卡纸。
原因：进纸轮老化打滑。
处理：更换进纸轮并清洁纸道。
结果：连续打印五十页无卡纸，客户验收通过。',
 '频繁卡纸，进纸轮老化，更换进纸轮', 'CN-NORTH', 'PAPER', 3001,
 'PENDING', TRUE, 0, 'PENDING', 0, 'system-seed'),

('KD-HIST-004', 1, '历史工单 HO-2025-004：打印偏色', 'HISTORICAL_WORK_ORDER', 'TEXT',
 '0000000000000000000000000000000000000000000000000000000000000104',
 '2000000000000000000000000000000000000000000000000000000000000104',
 '# 历史工单 HO-2025-004
产品：彩色一体机；区域：CN-SOUTH；优先级：P3。
故障：彩色打印明显偏色。
原因：硒鼓安装不到位。
处理：重新安装硒鼓并执行色彩校准。
结果：色彩校准通过，客户验收通过。',
 '打印偏色，硒鼓安装不到位，色彩校准', 'CN-SOUTH', 'HARDWARE', 3001,
 'PENDING', TRUE, 0, 'PENDING', 0, 'system-seed'),

('KD-HIST-005', 1, '历史工单 HO-2025-005：扫描模糊', 'HISTORICAL_WORK_ORDER', 'TEXT',
 '0000000000000000000000000000000000000000000000000000000000000105',
 '2000000000000000000000000000000000000000000000000000000000000105',
 '# 历史工单 HO-2025-005
产品：多功能一体机；区域：CN-EAST；优先级：P2。
故障：扫描件模糊有白条。
原因：扫描玻璃污染。
处理：清洁扫描玻璃与白板。
结果：扫描清晰，客户验收通过。',
 '扫描模糊，扫描玻璃污染，清洁扫描玻璃', 'CN-EAST', 'SCAN', 3001,
 'PENDING', TRUE, 0, 'PENDING', 0, 'system-seed'),

('KD-HIST-006', 1, '历史工单 HO-2025-006：网络离线', 'HISTORICAL_WORK_ORDER', 'TEXT',
 '0000000000000000000000000000000000000000000000000000000000000106',
 '2000000000000000000000000000000000000000000000000000000000000106',
 '# 历史工单 HO-2025-006
产品：网络打印机；区域：CN-WEST；优先级：P2。
故障：打印机网络频繁离线。
原因：网卡配置丢失。
处理：恢复静态网络配置并重启网卡。
结果：连续在线，客户验收通过。',
 '网络离线，网卡配置丢失，恢复网络配置', 'CN-WEST', 'NETWORK', 3001,
 'PENDING', TRUE, 0, 'PENDING', 0, 'system-seed'),

('KD-HIST-007', 1, '历史工单 HO-2025-007：异味冒烟', 'HISTORICAL_WORK_ORDER', 'TEXT',
 '0000000000000000000000000000000000000000000000000000000000000107',
 '2000000000000000000000000000000000000000000000000000000000000107',
 '# 历史工单 HO-2025-007
产品：激光打印机；区域：CN-NORTH；优先级：P1。
故障：设备异味并冒烟。
原因：定影加热异常。
处理：立即断电，更换定影单元并检查温控。
结果：温度正常，客户验收通过。',
 '异味冒烟，定影加热异常，更换定影单元', 'CN-NORTH', 'SAFETY', 3001,
 'PENDING', TRUE, 0, 'PENDING', 0, 'system-seed'),

('KD-HIST-008', 1, '历史工单 HO-2025-008：多页进纸', 'HISTORICAL_WORK_ORDER', 'TEXT',
 '0000000000000000000000000000000000000000000000000000000000000108',
 '2000000000000000000000000000000000000000000000000000000000000108',
 '# 历史工单 HO-2025-008
产品：激光打印机；区域：CN-SOUTH；优先级：P2。
故障：一次进多页纸。
原因：分离垫磨损。
处理：更换分离垫并调整纸盒。
结果：单页进纸稳定，客户验收通过。',
 '多页进纸，分离垫磨损，更换分离垫', 'CN-SOUTH', 'PAPER', 3001,
 'PENDING', TRUE, 0, 'PENDING', 0, 'system-seed'),

('KD-HIST-009', 1, '历史工单 HO-2025-009：驱动无法安装', 'HISTORICAL_WORK_ORDER', 'TEXT',
 '0000000000000000000000000000000000000000000000000000000000000109',
 '2000000000000000000000000000000000000000000000000000000000000109',
 '# 历史工单 HO-2025-009
产品：激光打印机；区域：CN-EAST；优先级：P3。
故障：新电脑无法安装打印机驱动。
原因：驱动版本与操作系统不匹配。
处理：安装匹配版本的官方驱动。
结果：驱动安装成功，客户验收通过。',
 '驱动无法安装，驱动版本不匹配，安装官方驱动', 'CN-EAST', 'DRIVER', 3001,
 'PENDING', TRUE, 0, 'PENDING', 0, 'system-seed'),

('KD-HIST-010', 1, '历史工单 HO-2025-010：打印空白', 'HISTORICAL_WORK_ORDER', 'TEXT',
 '0000000000000000000000000000000000000000000000000000000000000110',
 '2000000000000000000000000000000000000000000000000000000000000110',
 '# 历史工单 HO-2025-010
产品：激光打印机；区域：CN-WEST；优先级：P2。
故障：打印整页空白。
原因：新硒鼓保护片未拆除。
处理：取出硒鼓拆除保护片并重新安装。
结果：打印正常，客户验收通过。',
 '打印空白，硒鼓保护片未拆，重新安装硒鼓', 'CN-WEST', 'HARDWARE', 3001,
 'PENDING', TRUE, 0, 'PENDING', 0, 'system-seed'),

('KD-HIST-011', 1, '历史工单 HO-2025-011：复印有条纹', 'HISTORICAL_WORK_ORDER', 'TEXT',
 '0000000000000000000000000000000000000000000000000000000000000111',
 '2000000000000000000000000000000000000000000000000000000000000111',
 '# 历史工单 HO-2025-011
产品：多功能一体机；区域：CN-NORTH；优先级：P2。
故障：复印出现横向条纹。
原因：扫描组件脏污。
处理：清洁扫描组件与反光镜。
结果：复印清晰，客户验收通过。',
 '复印有条纹，扫描组件脏污，清洁扫描组件', 'CN-NORTH', 'SCAN', 3001,
 'PENDING', TRUE, 0, 'PENDING', 0, 'system-seed'),

('KD-HIST-012', 1, '历史工单 HO-2025-012：面板报错 E000', 'HISTORICAL_WORK_ORDER', 'TEXT',
 '0000000000000000000000000000000000000000000000000000000000000112',
 '2000000000000000000000000000000000000000000000000000000000000112',
 '# 历史工单 HO-2025-012
产品：激光打印机；区域：CN-SOUTH；优先级：P1。
故障：面板报错 E000 无法打印。
原因：定影温度异常，热敏电阻失效。
处理：更换热敏电阻并复位故障。
结果：错误消除，客户验收通过。',
 '面板报错 E000，定影温度异常，更换热敏电阻', 'CN-SOUTH', 'HARDWARE', 3001,
 'PENDING', TRUE, 0, 'PENDING', 0, 'system-seed'),

('KD-HIST-013', 1, '历史工单 HO-2025-013：双面卡纸', 'HISTORICAL_WORK_ORDER', 'TEXT',
 '0000000000000000000000000000000000000000000000000000000000000113',
 '2000000000000000000000000000000000000000000000000000000000000113',
 '# 历史工单 HO-2025-013
产品：双面打印机；区域：CN-EAST；优先级：P2。
故障：双面打印时卡纸。
原因：翻转导纸板变形。
处理：更换翻转导纸板并校准。
结果：双面打印顺畅，客户验收通过。',
 '双面卡纸，翻转导纸板变形，更换导纸板', 'CN-EAST', 'PAPER', 3001,
 'PENDING', TRUE, 0, 'PENDING', 0, 'system-seed'),

('KD-HIST-014', 1, '历史工单 HO-2025-014：无线连接失败', 'HISTORICAL_WORK_ORDER', 'TEXT',
 '0000000000000000000000000000000000000000000000000000000000000114',
 '2000000000000000000000000000000000000000000000000000000000000114',
 '# 历史工单 HO-2025-014
产品：无线一体机；区域：CN-WEST；优先级：P3。
故障：无法连接无线网络。
原因：无线模块未启用。
处理：启用无线模块并重新配置网络。
结果：无线打印正常，客户验收通过。',
 '无线连接失败，无线模块未启用，重新配置网络', 'CN-WEST', 'NETWORK', 3001,
 'PENDING', TRUE, 0, 'PENDING', 0, 'system-seed'),

('KD-HIST-015', 1, '历史工单 HO-2025-015：出纸褶皱', 'HISTORICAL_WORK_ORDER', 'TEXT',
 '0000000000000000000000000000000000000000000000000000000000000115',
 '2000000000000000000000000000000000000000000000000000000000000115',
 '# 历史工单 HO-2025-015
产品：激光打印机；区域：CN-NORTH；优先级：P2。
故障：出纸明显褶皱。
原因：出纸辊压力不均。
处理：调整出纸辊压力并更换磨损辊。
结果：出纸平整，客户验收通过。',
 '出纸褶皱，出纸辊压力不均，调整出纸辊', 'CN-NORTH', 'PAPER', 3001,
 'PENDING', TRUE, 0, 'PENDING', 0, 'system-seed'),

('KD-HIST-016', 1, '历史工单 HO-2025-016：传真失败', 'HISTORICAL_WORK_ORDER', 'TEXT',
 '0000000000000000000000000000000000000000000000000000000000000116',
 '2000000000000000000000000000000000000000000000000000000000000116',
 '# 历史工单 HO-2025-016
产品：传真一体机；区域：CN-SOUTH；优先级：P2。
故障：传真发送失败。
原因：电话线接触不良。
处理：重新插拔电话线并测试线路。
结果：传真收发正常，客户验收通过。',
 '传真失败，电话线接触不良，重新插拔电话线', 'CN-SOUTH', 'NETWORK', 3001,
 'PENDING', TRUE, 0, 'PENDING', 0, 'system-seed'),

('KD-HIST-017', 1, '历史工单 HO-2025-017：漏粉', 'HISTORICAL_WORK_ORDER', 'TEXT',
 '0000000000000000000000000000000000000000000000000000000000000117',
 '2000000000000000000000000000000000000000000000000000000000000117',
 '# 历史工单 HO-2025-017
产品：激光打印机；区域：CN-EAST；优先级：P1。
故障：设备内部漏粉。
原因：粉盒密封圈破损。
处理：更换粉盒并清理残粉。
结果：无漏粉，客户验收通过。',
 '漏粉，粉盒密封圈破损，更换粉盒', 'CN-EAST', 'HARDWARE', 3001,
 'PENDING', TRUE, 0, 'PENDING', 0, 'system-seed'),

('KD-HIST-018', 1, '历史工单 HO-2025-018：扫描卡纸', 'HISTORICAL_WORK_ORDER', 'TEXT',
 '0000000000000000000000000000000000000000000000000000000000000118',
 '2000000000000000000000000000000000000000000000000000000000000118',
 '# 历史工单 HO-2025-018
产品：多功能一体机；区域：CN-WEST；优先级：P2。
故障：自动进纸扫描时卡纸。
原因：进纸传感器脏污。
处理：清洁进纸传感器并测试。
结果：连续扫描无卡纸，客户验收通过。',
 '扫描卡纸，进纸传感器脏污，清洁传感器', 'CN-WEST', 'SCAN', 3001,
 'PENDING', TRUE, 0, 'PENDING', 0, 'system-seed'),

('KD-HIST-019', 1, '历史工单 HO-2025-019：打印速度慢', 'HISTORICAL_WORK_ORDER', 'TEXT',
 '0000000000000000000000000000000000000000000000000000000000000119',
 '2000000000000000000000000000000000000000000000000000000000000119',
 '# 历史工单 HO-2025-019
产品：激光打印机；区域：CN-NORTH；优先级：P3。
故障：打印速度明显变慢。
原因：高精度模式启用。
处理：调整打印模式并清理后台任务。
结果：速度恢复，客户验收通过。',
 '打印速度慢，高精度模式启用，调整打印模式', 'CN-NORTH', 'CONFIG', 3001,
 'PENDING', TRUE, 0, 'PENDING', 0, 'system-seed'),

('KD-HIST-020', 1, '历史工单 HO-2025-020：无法双面打印', 'HISTORICAL_WORK_ORDER', 'TEXT',
 '0000000000000000000000000000000000000000000000000000000000000120',
 '2000000000000000000000000000000000000000000000000000000000000120',
 '# 历史工单 HO-2025-020
产品：激光打印机；区域：CN-SOUTH；优先级：P2。
故障：无法启用双面打印。
原因：双面单元未安装。
处理：安装双面单元并更新驱动配置。
结果：双面打印正常，客户验收通过。',
 '无法双面打印，双面单元未安装，安装双面单元', 'CN-SOUTH', 'HARDWARE', 3001,
 'PENDING', TRUE, 0, 'PENDING', 0, 'system-seed');