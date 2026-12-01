-- P1：认证与权限模型、主数据、审计基础。
-- 为便于 H2 MySQL 兼容模式重复测试，DDL 不写 ENGINE/CHARSET 子句；
-- InnoDB 与 UTF8MB4 由 MySQL 服务端启动参数统一保证（deploy/docker-compose.yml）。

CREATE TABLE sf_user (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    username VARCHAR(64) NOT NULL,
    password_hash VARCHAR(100) NOT NULL,
    display_name VARCHAR(100) NOT NULL,
    status VARCHAR(32) NOT NULL,
    created_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    CONSTRAINT uk_sf_user_username UNIQUE (username)
);

CREATE TABLE sf_role (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    code VARCHAR(64) NOT NULL,
    name VARCHAR(100) NOT NULL,
    description VARCHAR(255),
    CONSTRAINT uk_sf_role_code UNIQUE (code)
);

CREATE TABLE sf_permission (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    code VARCHAR(96) NOT NULL,
    description VARCHAR(255),
    CONSTRAINT uk_sf_permission_code UNIQUE (code)
);

CREATE TABLE sf_user_role (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT NOT NULL,
    role_id BIGINT NOT NULL,
    CONSTRAINT uk_sf_user_role UNIQUE (user_id, role_id)
);

CREATE TABLE sf_role_permission (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    role_id BIGINT NOT NULL,
    permission_id BIGINT NOT NULL,
    CONSTRAINT uk_sf_role_permission UNIQUE (role_id, permission_id)
);

CREATE TABLE sf_user_region (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT NOT NULL,
    region_code VARCHAR(32) NOT NULL,
    CONSTRAINT uk_sf_user_region UNIQUE (user_id, region_code)
);

CREATE TABLE sf_customer (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    customer_no VARCHAR(32) NOT NULL,
    name VARCHAR(200) NOT NULL,
    customer_type VARCHAR(32) NOT NULL,
    contact_name VARCHAR(100) NOT NULL,
    contact_phone VARCHAR(32) NOT NULL,
    region_code VARCHAR(32) NOT NULL,
    address VARCHAR(500) NOT NULL,
    status VARCHAR(32) NOT NULL,
    created_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    CONSTRAINT uk_sf_customer_no UNIQUE (customer_no)
);

CREATE INDEX idx_sf_customer_region ON sf_customer (region_code);

CREATE TABLE sf_product_model (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    model_code VARCHAR(64) NOT NULL,
    model_name VARCHAR(200) NOT NULL,
    category VARCHAR(64) NOT NULL,
    brand VARCHAR(64) NOT NULL,
    default_warranty_months INT NOT NULL,
    status VARCHAR(32) NOT NULL,
    created_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    CONSTRAINT uk_sf_product_model_code UNIQUE (model_code)
);

CREATE TABLE sf_customer_product (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    customer_id BIGINT NOT NULL,
    product_model_id BIGINT NOT NULL,
    serial_no VARCHAR(128) NOT NULL,
    purchase_date DATE,
    delivery_date DATE,
    warranty_months INT,
    extended_warranty_end DATE,
    region_code VARCHAR(32) NOT NULL,
    status VARCHAR(32) NOT NULL,
    created_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    CONSTRAINT uk_sf_customer_product_serial UNIQUE (product_model_id, serial_no)
);

CREATE INDEX idx_sf_customer_product_customer ON sf_customer_product (customer_id);
CREATE INDEX idx_sf_customer_product_region ON sf_customer_product (region_code);

CREATE TABLE sf_engineer (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT,
    engineer_no VARCHAR(32) NOT NULL,
    engineer_name VARCHAR(100) NOT NULL,
    region_code VARCHAR(32) NOT NULL,
    max_active_orders INT NOT NULL,
    active_order_count INT NOT NULL,
    employment_status VARCHAR(32) NOT NULL,
    accepting_orders BOOLEAN NOT NULL,
    created_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    CONSTRAINT uk_sf_engineer_no UNIQUE (engineer_no),
    CONSTRAINT uk_sf_engineer_user UNIQUE (user_id)
);

CREATE INDEX idx_sf_engineer_region ON sf_engineer (region_code);

CREATE TABLE sf_engineer_skill (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    engineer_id BIGINT NOT NULL,
    product_category VARCHAR(64) NOT NULL,
    skill_type VARCHAR(64) NOT NULL,
    skill_level VARCHAR(32) NOT NULL,
    certified BOOLEAN NOT NULL,
    CONSTRAINT uk_sf_engineer_skill UNIQUE (engineer_id, product_category, skill_type)
);

CREATE TABLE sf_spare_part (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    part_code VARCHAR(64) NOT NULL,
    part_name VARCHAR(200) NOT NULL,
    specification VARCHAR(200),
    unit VARCHAR(32) NOT NULL,
    status VARCHAR(32) NOT NULL,
    created_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    CONSTRAINT uk_sf_spare_part_code UNIQUE (part_code)
);

CREATE TABLE sf_part_model_compatibility (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    spare_part_id BIGINT NOT NULL,
    product_model_id BIGINT NOT NULL,
    compatible BOOLEAN NOT NULL,
    note VARCHAR(255),
    CONSTRAINT uk_sf_part_model_compat UNIQUE (spare_part_id, product_model_id)
);

CREATE TABLE sf_inventory (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    warehouse_code VARCHAR(32) NOT NULL,
    spare_part_id BIGINT NOT NULL,
    on_hand_stock INT NOT NULL,
    reserved_stock INT NOT NULL,
    version INT NOT NULL,
    created_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    CONSTRAINT uk_sf_inventory UNIQUE (warehouse_code, spare_part_id),
    CONSTRAINT ck_sf_inventory_non_negative CHECK (on_hand_stock >= 0 AND reserved_stock >= 0
                                                  AND reserved_stock <= on_hand_stock)
);

CREATE TABLE sf_audit_log (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    operator VARCHAR(64) NOT NULL,
    action VARCHAR(64) NOT NULL,
    resource VARCHAR(96) NOT NULL,
    resource_id VARCHAR(64),
    result VARCHAR(16) NOT NULL,
    params_masked VARCHAR(2000),
    trace_id VARCHAR(64),
    ip VARCHAR(64),
    created_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3)
);

CREATE INDEX idx_sf_audit_log_operator ON sf_audit_log (operator);

CREATE TABLE sf_seed_metadata (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    dataset_key VARCHAR(64) NOT NULL,
    dataset_version VARCHAR(32) NOT NULL,
    fictional BOOLEAN NOT NULL,
    description VARCHAR(500) NOT NULL,
    created_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    CONSTRAINT uk_sf_seed_metadata_key UNIQUE (dataset_key)
);
