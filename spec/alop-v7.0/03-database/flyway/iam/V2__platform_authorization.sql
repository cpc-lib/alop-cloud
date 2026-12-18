CREATE TABLE platform_role (
    id BIGINT PRIMARY KEY,
    role_code VARCHAR(64) NOT NULL,
    role_name VARCHAR(128) NOT NULL,
    status VARCHAR(32) NOT NULL,
    risk_level INT NOT NULL DEFAULT 1,
    version INT NOT NULL DEFAULT 0,
    created_by BIGINT NULL,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_by BIGINT NULL,
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    UNIQUE KEY uk_platform_role_code(role_code)
);

CREATE TABLE platform_permission (
    id BIGINT PRIMARY KEY,
    permission_code VARCHAR(128) NOT NULL,
    permission_name VARCHAR(128) NOT NULL,
    module_code VARCHAR(64) NOT NULL,
    status VARCHAR(32) NOT NULL,
    version INT NOT NULL DEFAULT 0,
    created_by BIGINT NULL,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_by BIGINT NULL,
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    UNIQUE KEY uk_platform_permission_code(permission_code)
);

CREATE TABLE platform_role_permission (
    role_id BIGINT NOT NULL,
    permission_id BIGINT NOT NULL,
    created_by BIGINT NULL,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY(role_id, permission_id)
);

CREATE TABLE platform_user_role (
    user_id BIGINT NOT NULL,
    role_id BIGINT NOT NULL,
    status VARCHAR(32) NOT NULL,
    version INT NOT NULL DEFAULT 0,
    created_by BIGINT NULL,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_by BIGINT NULL,
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY(user_id, role_id),
    KEY idx_platform_user_role_status(user_id, status)
);

INSERT INTO platform_permission
    (id, permission_code, permission_name, module_code, status)
VALUES
    (700000000001, 'platform:tenant:create', 'Create tenant', 'platform', 'ACTIVE');

INSERT INTO platform_role
    (id, role_code, role_name, status, risk_level)
VALUES
    (700000000001, 'PLATFORM_TENANT_OPERATOR', 'Platform tenant operator', 'ACTIVE', 3);

INSERT INTO platform_role_permission(role_id, permission_id)
VALUES (700000000001, 700000000001);
