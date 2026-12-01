-- P1 虚构演示数据：角色与功能权限（文档 3.1 / 3.3）。
-- 所有数据均为本地演示用途，不对应任何真实企业或真实人员。

INSERT INTO sf_role (id, code, name, description) VALUES
(1, 'CUSTOMER_SERVICE', '客服', '登记报修、联系客户、补充信息、提交验收记录'),
(2, 'DISPATCHER', '调度员', '待派工单、自动派单、人工派单与改派'),
(3, 'ENGINEER', '维修工程师', '接单、维修记录、备件与报价申请'),
(4, 'WAREHOUSE_KEEPER', '仓库管理员', '备件、库存、预占、领用与归还'),
(5, 'SERVICE_MANAGER', '服务主管', '报价审批、升级与异常处理'),
(6, 'ADMIN', '系统管理员', '用户、角色、政策、知识库与系统配置');

INSERT INTO sf_permission (id, code, description) VALUES
(1, 'service-request:write', '登记报修'),
(2, 'work-order:read', '查看工单'),
(3, 'work-order:dispatch', '派单'),
(4, 'work-order:repair', '填写维修记录'),
(5, 'work-order:accept', '录入验收'),
(6, 'spare-part:write', '维护备件主数据'),
(7, 'quote:submit', '提交报价'),
(8, 'approval:decide', '审批决定'),
(9, 'knowledge:write', '维护知识库'),
(10, 'agent:run', '启动 Agent 调查'),
(11, 'evaluation:run', '运行评测'),
(12, 'admin:config', '系统配置'),
(13, 'customer:read', '查看客户'),
(14, 'customer:write', '维护客户'),
(15, 'customer-product:read', '查看客户产品'),
(16, 'customer-product:write', '维护客户产品'),
(17, 'product-model:read', '查看产品型号'),
(18, 'product-model:write', '维护产品型号'),
(19, 'engineer:read', '查看工程师'),
(20, 'engineer:write', '维护工程师'),
(21, 'spare-part:read', '查看备件'),
(22, 'audit:read', '查看审计日志');

-- 客服：可维护客户与产品，但不能填写维修结果。
INSERT INTO sf_role_permission (role_id, permission_id) VALUES
(1, 1), (1, 2), (1, 5), (1, 7), (1, 13), (1, 14), (1, 15), (1, 16), (1, 17), (1, 19), (1, 21);
-- 调度员：只可只读主数据，工单派单权限在 P3 启用。
INSERT INTO sf_role_permission (role_id, permission_id) VALUES
(2, 2), (2, 3), (2, 13), (2, 15), (2, 17), (2, 19), (2, 21);
-- 工程师：只读主数据，维修/报价权限在 P4 启用。
INSERT INTO sf_role_permission (role_id, permission_id) VALUES
(3, 2), (3, 4), (3, 7), (3, 17), (3, 19), (3, 21);
-- 仓库管理员：可维护备件，不接触维修结论与验收。
INSERT INTO sf_role_permission (role_id, permission_id) VALUES
(4, 2), (4, 6), (4, 17), (4, 21);
-- 服务主管：拥有审批与审计查看权。
INSERT INTO sf_role_permission (role_id, permission_id) VALUES
(5, 2), (5, 8), (5, 9), (5, 10), (5, 11), (5, 13), (5, 15), (5, 17), (5, 19), (5, 21), (5, 22);
-- 管理员：拥有系统配置与全量主数据维护权，但不自动获得 approval:decide（文档 3.2.6）。
INSERT INTO sf_role_permission (role_id, permission_id) VALUES
(6, 1), (6, 2), (6, 9), (6, 10), (6, 11), (6, 12), (6, 13), (6, 14), (6, 15), (6, 16),
(6, 17), (6, 18), (6, 19), (6, 20), (6, 21), (6, 22);
