-- P1 虚构演示种子数据（文档 25.1 的主数据部分）。
-- 全部数据为本地虚构演示数据，不代表任何真实企业、客户、人员或产品。
-- 开发用户口令不写入仓库：password_hash 为未初始化占位值，由 DevUserInitializer
-- 读取 SF_DEV_USER_PASSWORD 环境变量后使用 BCrypt 生成并启用账号。

INSERT INTO sf_user (id, username, password_hash, display_name, status) VALUES
(1001, 'admin', '!UNINITIALIZED', '演示-系统管理员', 'PENDING_INIT'),
(1002, 'cs01', '!UNINITIALIZED', '演示-客服甲', 'PENDING_INIT'),
(1003, 'dispatcher-east', '!UNINITIALIZED', '演示-华东调度', 'PENDING_INIT'),
(1004, 'dispatcher-north', '!UNINITIALIZED', '演示-华北调度', 'PENDING_INIT'),
(1005, 'engineer-e01', '!UNINITIALIZED', '演示-华东工程师一', 'PENDING_INIT'),
(1006, 'engineer-e02', '!UNINITIALIZED', '演示-华东工程师二', 'PENDING_INIT'),
(1007, 'engineer-e03', '!UNINITIALIZED', '演示-华东工程师三', 'PENDING_INIT'),
(1008, 'engineer-n01', '!UNINITIALIZED', '演示-华北工程师一', 'PENDING_INIT'),
(1009, 'engineer-n02', '!UNINITIALIZED', '演示-华北工程师二', 'PENDING_INIT'),
(1010, 'engineer-s01', '!UNINITIALIZED', '演示-华南工程师一', 'PENDING_INIT'),
(1011, 'warehouse01', '!UNINITIALIZED', '演示-仓库管理员', 'PENDING_INIT'),
(1012, 'manager01', '!UNINITIALIZED', '演示-服务主管', 'PENDING_INIT');

INSERT INTO sf_user_role (user_id, role_id) VALUES
(1001, 6), (1002, 1), (1003, 2), (1004, 2),
(1005, 3), (1006, 3), (1007, 3), (1008, 3), (1009, 3), (1010, 3),
(1011, 4), (1012, 5);

-- 调度员与工程师的数据范围：仅可访问下列服务区域。
INSERT INTO sf_user_region (user_id, region_code) VALUES
(1003, 'CN-EAST'), (1004, 'CN-NORTH'),
(1005, 'CN-EAST'), (1006, 'CN-EAST'), (1007, 'CN-EAST'),
(1008, 'CN-NORTH'), (1009, 'CN-NORTH'), (1010, 'CN-SOUTH');

INSERT INTO sf_customer (id, customer_no, name, customer_type, contact_name, contact_phone, region_code, address, status) VALUES
(2001, 'CUS-DEMO-001', '演示客户-华东制造', 'ENTERPRISE', '演示联系人-甲', '13800000001', 'CN-EAST', '演示地址-华东-01', 'ACTIVE'),
(2002, 'CUS-DEMO-002', '演示客户-华东物流', 'SMB', '演示联系人-乙', '13800000002', 'CN-EAST', '演示地址-华东-02', 'ACTIVE'),
(2003, 'CUS-DEMO-003', '演示客户-华北科技', 'ENTERPRISE', '演示联系人-丙', '13800000003', 'CN-NORTH', '演示地址-华北-03', 'ACTIVE'),
(2004, 'CUS-DEMO-004', '演示客户-华北院校', 'GOVERNMENT', '演示联系人-丁', '13800000004', 'CN-NORTH', '演示地址-华北-04', 'ACTIVE'),
(2005, 'CUS-DEMO-005', '演示客户-华南贸易', 'SMB', '演示联系人-戊', '13800000005', 'CN-SOUTH', '演示地址-华南-05', 'ACTIVE'),
(2006, 'CUS-DEMO-006', '演示客户-华南服务', 'ENTERPRISE', '演示联系人-己', '13800000006', 'CN-SOUTH', '演示地址-华南-06', 'INACTIVE');

INSERT INTO sf_product_model (id, model_code, model_name, category, brand, default_warranty_months, status) VALUES
(3001, 'PM-DEMO-001', '演示打印一体机 A1', 'PRINTER', 'DEMO-BRAND', 24, 'ACTIVE'),
(3002, 'PM-DEMO-002', '演示打印一体机 A2', 'PRINTER', 'DEMO-BRAND', 24, 'ACTIVE'),
(3003, 'PM-DEMO-003', '演示复印机 B1', 'COPIER', 'DEMO-BRAND', 36, 'ACTIVE'),
(3004, 'PM-DEMO-004', '演示复印机 B2', 'COPIER', 'DEMO-BRAND', 36, 'ACTIVE'),
(3005, 'PM-DEMO-005', '演示扫描仪 C1', 'SCANNER', 'DEMO-BRAND', 24, 'ACTIVE'),
(3006, 'PM-DEMO-006', '演示扫描仪 C2', 'SCANNER', 'DEMO-BRAND', 24, 'ACTIVE'),
(3007, 'PM-DEMO-007', '演示传真机 D1', 'FAX', 'DEMO-BRAND', 12, 'ACTIVE'),
(3008, 'PM-DEMO-008', '演示停产机型 Z0', 'PRINTER', 'DEMO-BRAND', 12, 'DISCONTINUED');

INSERT INTO sf_customer_product (id, customer_id, product_model_id, serial_no, purchase_date, delivery_date, warranty_months, extended_warranty_end, region_code, status) VALUES
(4001, 2001, 3001, 'SN-DEMO-0001', '2024-01-15', '2024-01-20', 24, '2027-06-30', 'CN-EAST', 'ACTIVE'),
(4002, 2001, 3003, 'SN-DEMO-0002', '2024-03-02', '2024-03-08', 36, NULL, 'CN-EAST', 'ACTIVE'),
(4003, 2002, 3002, 'SN-DEMO-0003', '2024-05-11', '2024-05-18', 24, NULL, 'CN-EAST', 'ACTIVE'),
(4004, 2002, 3005, 'SN-DEMO-0004', '2024-06-21', '2024-06-25', 24, NULL, 'CN-EAST', 'ACTIVE'),
(4005, 2003, 3001, 'SN-DEMO-0005', '2024-02-09', '2024-02-14', 24, NULL, 'CN-NORTH', 'ACTIVE'),
(4006, 2003, 3004, 'SN-DEMO-0006', '2024-07-03', '2024-07-10', 36, NULL, 'CN-NORTH', 'ACTIVE'),
(4007, 2004, 3006, 'SN-DEMO-0007', '2024-08-19', '2024-08-23', 24, NULL, 'CN-NORTH', 'ACTIVE'),
(4008, 2004, 3007, 'SN-DEMO-0008', '2024-09-01', '2024-09-06', 12, NULL, 'CN-NORTH', 'ACTIVE'),
(4009, 2005, 3002, 'SN-DEMO-0009', '2024-10-12', '2024-10-18', 24, NULL, 'CN-SOUTH', 'ACTIVE'),
(4010, 2005, 3004, 'SN-DEMO-0010', '2024-11-05', '2024-11-11', 36, NULL, 'CN-SOUTH', 'ACTIVE'),
(4011, 2006, 3008, 'SN-DEMO-0011', '2023-12-01', '2023-12-08', 12, NULL, 'CN-SOUTH', 'RETIRED'),
(4012, 2006, 3005, 'SN-DEMO-0012', '2025-01-07', '2025-01-12', 24, NULL, 'CN-SOUTH', 'ACTIVE');

INSERT INTO sf_engineer (id, user_id, engineer_no, engineer_name, region_code, max_active_orders, active_order_count, employment_status, accepting_orders) VALUES
(5001, 1005, 'ENG-DEMO-001', '演示工程师-华东一', 'CN-EAST', 5, 2, 'ACTIVE', TRUE),
(5002, 1006, 'ENG-DEMO-002', '演示工程师-华东二', 'CN-EAST', 4, 4, 'ACTIVE', TRUE),
(5003, 1007, 'ENG-DEMO-003', '演示工程师-华东三', 'CN-EAST', 6, 0, 'ACTIVE', TRUE),
(5004, 1008, 'ENG-DEMO-004', '演示工程师-华北一', 'CN-NORTH', 5, 1, 'ACTIVE', TRUE),
(5005, 1009, 'ENG-DEMO-005', '演示工程师-华北二', 'CN-NORTH', 3, 3, 'ON_LEAVE', FALSE),
(5006, 1010, 'ENG-DEMO-006', '演示工程师-华南一', 'CN-SOUTH', 4, 1, 'ACTIVE', TRUE);

INSERT INTO sf_engineer_skill (id, engineer_id, product_category, skill_type, skill_level, certified) VALUES
(7001, 5001, 'PRINTER', 'PRODUCT_CATEGORY', 'SENIOR', TRUE),
(7002, 5001, 'COPIER', 'PRODUCT_CATEGORY', 'INTERMEDIATE', TRUE),
(7003, 5002, 'PRINTER', 'PRODUCT_CATEGORY', 'EXPERT', TRUE),
(7004, 5002, 'SCANNER', 'PRODUCT_CATEGORY', 'JUNIOR', FALSE),
(7005, 5003, 'COPIER', 'PRODUCT_CATEGORY', 'SENIOR', TRUE),
(7006, 5003, 'PRINTER', 'PRODUCT_CATEGORY', 'INTERMEDIATE', TRUE),
(7007, 5004, 'PRINTER', 'PRODUCT_CATEGORY', 'SENIOR', TRUE),
(7008, 5004, 'COPIER', 'PRODUCT_CATEGORY', 'INTERMEDIATE', TRUE),
(7009, 5005, 'SCANNER', 'PRODUCT_CATEGORY', 'EXPERT', TRUE),
(7010, 5005, 'PRINTER', 'PRODUCT_CATEGORY', 'INTERMEDIATE', TRUE),
(7011, 5006, 'FAX', 'PRODUCT_CATEGORY', 'SENIOR', TRUE),
(7012, 5006, 'PRINTER', 'PRODUCT_CATEGORY', 'JUNIOR', TRUE);

INSERT INTO sf_spare_part (id, part_code, part_name, specification, unit, status) VALUES
(6001, 'PART-DEMO-001', '演示定影组件', '规格-A', '件', 'ACTIVE'),
(6002, 'PART-DEMO-002', '演示感光鼓', '规格-B', '件', 'ACTIVE'),
(6003, 'PART-DEMO-003', '演示进纸辊', '规格-C', '件', 'ACTIVE'),
(6004, 'PART-DEMO-004', '演示主控板', '规格-D', '块', 'ACTIVE'),
(6005, 'PART-DEMO-005', '演示电源模块', '规格-E', '件', 'ACTIVE'),
(6006, 'PART-DEMO-006', '演示扫描头', '规格-F', '件', 'ACTIVE'),
(6007, 'PART-DEMO-007', '演示操作面板', '规格-G', '件', 'ACTIVE'),
(6008, 'PART-DEMO-008', '演示排线', '规格-H', '根', 'ACTIVE'),
(6009, 'PART-DEMO-009', '演示废粉盒', '规格-I', '个', 'ACTIVE'),
(6010, 'PART-DEMO-010', '演示停产备件', '规格-J', '件', 'DISCONTINUED');

INSERT INTO sf_part_model_compatibility (id, spare_part_id, product_model_id, compatible, note) VALUES
(8001, 6001, 3001, TRUE, '演示适配关系'),
(8002, 6001, 3002, TRUE, '演示适配关系'),
(8003, 6002, 3001, TRUE, '演示适配关系'),
(8004, 6003, 3002, TRUE, '演示适配关系'),
(8005, 6004, 3003, TRUE, '演示适配关系'),
(8006, 6004, 3004, TRUE, '演示适配关系'),
(8007, 6005, 3003, TRUE, '演示适配关系'),
(8008, 6006, 3005, TRUE, '演示适配关系'),
(8009, 6006, 3006, TRUE, '演示适配关系'),
(8010, 6007, 3007, TRUE, '演示适配关系'),
(8011, 6008, 3001, TRUE, '演示适配关系'),
(8012, 6008, 3008, FALSE, '演示不适配关系'),
(8013, 6009, 3005, TRUE, '演示适配关系'),
(8014, 6009, 3006, TRUE, '演示适配关系'),
(8015, 6010, 3008, TRUE, '演示停产机型适配'),
(8016, 6002, 3003, FALSE, '演示不适配关系');

INSERT INTO sf_inventory (id, warehouse_code, spare_part_id, on_hand_stock, reserved_stock, version) VALUES
(9001, 'WH-EAST', 6001, 12, 2, 0),
(9002, 'WH-EAST', 6002, 5, 1, 0),
(9003, 'WH-EAST', 6003, 0, 0, 0),
(9004, 'WH-NORTH', 6004, 8, 3, 0),
(9005, 'WH-NORTH', 6005, 2, 0, 0),
(9006, 'WH-NORTH', 6006, 20, 5, 0),
(9007, 'WH-SOUTH', 6007, 1, 1, 0),
(9008, 'WH-SOUTH', 6008, 7, 0, 0),
(9009, 'WH-EAST', 6009, 3, 0, 0),
(9010, 'WH-NORTH', 6010, 6, 2, 0);

INSERT INTO sf_seed_metadata (id, dataset_key, dataset_version, fictional, description) VALUES
(1, 'IDENTITY', 'P1-DEMO-V1', TRUE, '虚构演示角色、权限与开发用户；口令由环境变量注入，不写入仓库'),
(2, 'MASTER_DATA', 'P1-DEMO-V1', TRUE, '虚构演示客户、产品型号、客户产品、工程师、备件与库存数据，不代表真实企业或客户');
