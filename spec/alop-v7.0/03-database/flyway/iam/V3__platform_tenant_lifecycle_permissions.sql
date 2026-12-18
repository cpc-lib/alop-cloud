INSERT INTO platform_permission
    (id, permission_code, permission_name, module_code, status)
VALUES
    (700000000002, 'platform:tenant:suspend', 'Suspend, resume, or terminate tenant', 'platform', 'ACTIVE');

INSERT INTO platform_role_permission(role_id, permission_id)
VALUES (700000000001, 700000000002);
