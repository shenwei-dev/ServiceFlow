-- ServiceFlow P0 基线迁移。
-- 说明：不使用 MySQL 专属的 ENGINE/CHARSET 子句，UTF8MB4 与 InnoDB 由 MySQL 服务端
-- 启动参数统一保证（deploy/docker-compose.yml），以便同一迁移可在 H2 MySQL 兼容模式下测试。
CREATE TABLE sf_baseline_probe (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    probe_key VARCHAR(64) NOT NULL,
    description VARCHAR(255) NOT NULL,
    created_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    CONSTRAINT uk_sf_baseline_probe_key UNIQUE (probe_key)
);

INSERT INTO sf_baseline_probe (probe_key, description)
VALUES ('P0_BASELINE', 'ServiceFlow P0 baseline migration applied');
