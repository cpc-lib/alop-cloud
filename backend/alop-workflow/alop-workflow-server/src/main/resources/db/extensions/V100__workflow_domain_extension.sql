-- Workflow domain extension tables complementing workflow_instance and workflow_task.
-- Compatible with MySQL 8 and H2 (MODE=MySQL;DATABASE_TO_LOWER=TRUE).

CREATE TABLE IF NOT EXISTS workflow_process_definition (
  id BIGINT PRIMARY KEY,
  tenant_id BIGINT NOT NULL,
  process_key VARCHAR(128) NOT NULL,
  version INT NOT NULL,
  display_name VARCHAR(256) NOT NULL,
  bpmn_resource_path VARCHAR(512) NOT NULL,
  allowed_business_types_json TEXT NOT NULL,
  active TINYINT(1) NOT NULL DEFAULT 1,
  UNIQUE KEY uk_wf_proc_def_tenant_key_ver (tenant_id, process_key, version)
);

CREATE TABLE IF NOT EXISTS workflow_approval_policy (
  id BIGINT PRIMARY KEY,
  tenant_id BIGINT NOT NULL,
  process_key VARCHAR(128) NOT NULL,
  version INT NOT NULL,
  active TINYINT(1) NOT NULL DEFAULT 1,
  rules_json TEXT NOT NULL,
  UNIQUE KEY uk_wf_approval_policy_tenant_key_ver (tenant_id, process_key, version)
);
