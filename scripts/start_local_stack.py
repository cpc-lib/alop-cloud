"""
One-command local E2E Docker Compose bootstrapper + verifier:
  1. Generates local CA + mTLS PKCS12 keystores/truststore via JDK keytool.
  2. Builds MySQL multi-schema init.sql directly from spec/alop-v7.0/03-database/flyway/*.sql + seed user/tenant.
  3. Builds 7 Spring Boot fat JARs + alop-admin-web dist/ + alop-miniapp H5 dist/ (unless --skip-build).
  4. Starts 14-container Compose stack (MySQL + Redis + RabbitMQ + Tenant + IAM + Asset + Reservation + CRM + Billing + Payment + Notification + Gateway + Admin Web + MiniApp H5).
  5. Verifies real HTTP E2E through Nginx/Gateway: Admin Web (5173) + MiniApp H5 C-portal (5174) + HMAC provider callbacks.
"""

from __future__ import annotations

import argparse
import hashlib
import hmac
import json
import os
import secrets
import shutil
import subprocess
import sys
import time
import urllib.error
import urllib.request
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
COMPOSE_DIR = ROOT / "deployment" / "docker-compose"
COMPOSE_FILE = COMPOSE_DIR / "docker-compose.local.yml"
CERT_DIR = COMPOSE_DIR / ".local-certs"
GEN_DIR = COMPOSE_DIR / ".generated"
PROJECT_NAME = "alop-local-e2e"

PASS_BCRYPT_DEMO = "$2a$10$IIoWhDB2aLZzeOYwUl3oleuebusrB4dYtAxaM1lFetZ4pSZc1k5gS"  # DemoPass#2026
SAN_EXT = (
    "SAN=DNS:alop-iam,DNS:alop-tenant,DNS:alop-gateway,DNS:alop-asset,"
    "DNS:alop-reservation,DNS:alop-crm,DNS:alop-billing,DNS:alop-payment,"
    "DNS:alop-notification,DNS:localhost,IP:127.0.0.1"
)


def run(cmd: list[str], cwd: Path | None = None, check: bool = True, env: dict[str, str] | None = None) -> subprocess.CompletedProcess:
    print("[RUN]", " ".join(cmd))
    return subprocess.run(cmd, cwd=str(cwd or ROOT), check=check, env=env)


def generate_certs() -> None:
    if CERT_DIR.exists():
        shutil.rmtree(CERT_DIR)
    CERT_DIR.mkdir(parents=True, exist_ok=True)
    pw = "changeit"

    run([
        "keytool", "-genkeypair", "-alias", "alop-ca", "-keyalg", "RSA", "-keysize", "2048",
        "-validity", "365", "-dname", "CN=alop-local-ca", "-ext", "bc:c",
        "-keystore", str(CERT_DIR / "ca.p12"), "-storetype", "PKCS12",
        "-storepass", pw, "-keypass", pw,
    ])
    run([
        "keytool", "-exportcert", "-alias", "alop-ca", "-rfc",
        "-keystore", str(CERT_DIR / "ca.p12"), "-storepass", pw,
        "-file", str(CERT_DIR / "ca.crt"),
    ])
    run([
        "keytool", "-importcert", "-noprompt", "-alias", "alop-ca",
        "-file", str(CERT_DIR / "ca.crt"),
        "-keystore", str(CERT_DIR / "truststore.p12"), "-storetype", "PKCS12",
        "-storepass", pw,
    ])

    def issue_signed_p12(alias: str, filename: str, cn: str, san: str | None) -> None:
        ks = CERT_DIR / filename
        csr = CERT_DIR / f"{alias}.csr"
        crt = CERT_DIR / f"{alias}.crt"
        run([
            "keytool", "-genkeypair", "-alias", alias, "-keyalg", "RSA", "-keysize", "2048",
            "-validity", "365", "-dname", f"CN={cn}",
            "-keystore", str(ks), "-storetype", "PKCS12", "-storepass", pw, "-keypass", pw,
        ])
        run([
            "keytool", "-certreq", "-alias", alias, "-keystore", str(ks), "-storepass", pw,
            "-file", str(csr),
        ])
        sign_cmd = [
            "keytool", "-gencert", "-infile", str(csr), "-outfile", str(crt), "-rfc",
            "-keystore", str(CERT_DIR / "ca.p12"), "-storepass", pw, "-alias", "alop-ca",
            "-validity", "365",
        ]
        if san:
            sign_cmd.extend(["-ext", san])
        run(sign_cmd)
        run([
            "keytool", "-importcert", "-noprompt", "-alias", "alop-ca",
            "-file", str(CERT_DIR / "ca.crt"),
            "-keystore", str(ks), "-storepass", pw,
        ])
        run([
            "keytool", "-importcert", "-noprompt", "-alias", alias,
            "-file", str(crt),
            "-keystore", str(ks), "-storepass", pw,
        ])
        csr.unlink(missing_ok=True)
        crt.unlink(missing_ok=True)

    issue_signed_p12("iam-server", "iam-server.p12", "alop-iam", SAN_EXT)
    issue_signed_p12("tenant-server", "tenant-server.p12", "alop-tenant", SAN_EXT)
    issue_signed_p12("client", "client.p12", "alop-mtls-client", SAN_EXT)
    print(f"[CERTS] Generated PKCS12 CA/mTLS stores under {CERT_DIR}")


def generate_init_sql() -> None:
    GEN_DIR.mkdir(parents=True, exist_ok=True)
    flyway = ROOT / "spec" / "alop-v7.0" / "03-database" / "flyway"

    def read_sqls(parts: list[Path]) -> str:
        return "\n".join(p.read_text(encoding="utf-8") for p in parts)

    iam_sql = read_sqls([
        flyway / "iam" / "V1__init.sql",
        flyway / "iam" / "V2__platform_authorization.sql",
        flyway / "iam" / "V3__platform_tenant_lifecycle_permissions.sql",
        flyway / "iam" / "V4__iam_signing_key.sql",
        ROOT / "backend" / "alop-iam" / "alop-iam-server" / "src" / "main" / "resources" / "db" / "extensions" / "V100__iam_external_identity.sql",
        ROOT / "backend" / "alop-iam" / "alop-iam-server" / "src" / "main" / "resources" / "db" / "extensions" / "V101__iam_password_credential.sql",
        ROOT / "backend" / "alop-iam" / "alop-iam-server" / "src" / "main" / "resources" / "db" / "extensions" / "V102__durable_saga_tables.sql",
        ROOT / "backend" / "alop-iam" / "alop-iam-server" / "src" / "main" / "resources" / "db" / "extensions" / "V103__iam_role_version.sql",
        flyway / "integration" / "V1__init.sql",
    ])
    tenant_sql = read_sqls([
        flyway / "tenant" / "V1__init.sql",
        flyway / "tenant" / "V2__tenant_create_request_id.sql",
        ROOT / "backend" / "alop-tenant" / "alop-tenant-server" / "src" / "main" / "resources" / "db" / "extensions" / "V100__durable_saga_tables.sql",
        flyway / "integration" / "V1__init.sql",
    ])
    asset_sql = read_sqls([
        flyway / "asset" / "V1__init.sql",
        flyway / "asset" / "V2__utility_meter_and_parking.sql",
        ROOT / "backend" / "alop-asset" / "alop-asset-server" / "src" / "main" / "resources" / "db" / "extensions" / "V100__sales_asset_extension.sql",
        ROOT / "backend" / "alop-asset" / "alop-asset-server" / "src" / "main" / "resources" / "db" / "extensions" / "V101__resource_listing_profile.sql",
        ROOT / "backend" / "alop-asset" / "alop-asset-server" / "src" / "main" / "resources" / "db" / "extensions" / "V102__asset_certificate_and_ownership.sql",
        ROOT / "backend" / "alop-asset" / "alop-asset-server" / "src" / "main" / "resources" / "db" / "extensions" / "V103__asset_org_scope.sql",
        ROOT / "backend" / "alop-asset" / "alop-asset-server" / "src" / "main" / "resources" / "db" / "extensions" / "V104__resource_and_listing_media.sql",
        ROOT / "backend" / "alop-asset" / "alop-asset-server" / "src" / "main" / "resources" / "db" / "extensions" / "V105__resource_prelisting_projection.sql",
        ROOT / "backend" / "alop-asset" / "alop-asset-server" / "src" / "main" / "resources" / "db" / "extensions" / "V106__durable_saga_tables.sql",
        ROOT / "backend" / "alop-asset" / "alop-asset-server" / "src" / "main" / "resources" / "db" / "extensions" / "V107__asset_concurrency_guards.sql",
        flyway / "integration" / "V1__init.sql",
    ])
    reservation_sql = read_sqls([
        flyway / "reservation" / "V1__init.sql",
        ROOT / "backend" / "alop-reservation" / "alop-reservation-server" / "src" / "main" / "resources" / "db" / "extensions" / "V100__durable_saga_tables.sql",
        flyway / "integration" / "V1__init.sql",
    ])
    crm_sql = read_sqls([
        flyway / "crm" / "V1__init.sql",
        flyway / "crm" / "V2__customer_vehicle.sql",
        flyway / "crm" / "V3__notification_contact_verification.sql",
        ROOT / "backend" / "alop-crm" / "alop-crm-server" / "src" / "main" / "resources" / "db" / "extensions" / "V100__crm_org_scope.sql",
        ROOT / "backend" / "alop-crm" / "alop-crm-server" / "src" / "main" / "resources" / "db" / "extensions" / "V101__durable_saga_tables.sql",
        flyway / "integration" / "V1__init.sql",
    ])
    billing_sql = read_sqls([
        flyway / "billing" / "V1__init.sql",
        flyway / "billing" / "V2__utility_property_parking_billing.sql",
        flyway / "billing" / "V3__utility_usage_period.sql",
        ROOT / "backend" / "alop-billing" / "alop-billing-server" / "src" / "main" / "resources" / "db" / "extensions" / "V100__sales_billing_extension.sql",
        ROOT / "backend" / "alop-billing" / "alop-billing-server" / "src" / "main" / "resources" / "db" / "extensions" / "V101__billing_org_scope.sql",
        ROOT / "backend" / "alop-billing" / "alop-billing-server" / "src" / "main" / "resources" / "db" / "extensions" / "V102__rent_and_utility_pricing_rules.sql",
        ROOT / "backend" / "alop-billing" / "alop-billing-server" / "src" / "main" / "resources" / "db" / "extensions" / "V103__durable_saga_tables.sql",
        flyway / "integration" / "V1__init.sql",
    ])
    payment_sql = read_sqls([
        flyway / "payment" / "V1__init.sql",
        flyway / "payment" / "V2__payment_domain_hardening.sql",
        ROOT / "backend" / "alop-payment" / "alop-payment-server" / "src" / "main" / "resources" / "db" / "extensions" / "V100__sales_payment_extension.sql",
        ROOT / "backend" / "alop-payment" / "alop-payment-server" / "src" / "main" / "resources" / "db" / "extensions" / "V101__withdraw_order.sql",
        ROOT / "backend" / "alop-payment" / "alop-payment-server" / "src" / "main" / "resources" / "db" / "extensions" / "V102__durable_saga_tables.sql",
        ROOT / "backend" / "alop-payment" / "alop-payment-server" / "src" / "main" / "resources" / "db" / "extensions" / "V103__payment_tx_notnull_unique.sql",
        flyway / "integration" / "V1__init.sql",
    ])
    finance_sql = read_sqls([
        flyway / "finance" / "V1__init.sql",
        flyway / "finance" / "V2__refund_amount_reservation.sql",
        flyway / "finance" / "V3__security_deposit_unidentified_collection.sql",
        ROOT / "backend" / "alop-finance" / "alop-finance-server" / "src" / "main" / "resources" / "db" / "extensions" / "V100__sales_finance_extension.sql",
        ROOT / "backend" / "alop-finance" / "alop-finance-server" / "src" / "main" / "resources" / "db" / "extensions" / "V101__durable_saga_tables.sql",
        ROOT / "backend" / "alop-finance" / "alop-finance-server" / "src" / "main" / "resources" / "db" / "extensions" / "V102__finance_allocation_quota_reservation.sql",
        flyway / "integration" / "V1__init.sql",
    ])
    notification_sql = read_sqls([
        flyway / "notification" / "V1__init_notification.sql",
        ROOT / "backend" / "alop-notification" / "alop-notification-server" / "src" / "main" / "resources" / "db" / "extensions" / "V100__durable_saga_tables.sql",
        flyway / "integration" / "V1__init.sql",
    ])
    search_ext_sql = read_sqls([
        ROOT / "backend" / "alop-search" / "alop-search-server" / "src" / "main" / "resources" / "db" / "extensions" / "V100__durable_saga_tables.sql",
    ])
    file_ext_sql = read_sqls([
        ROOT / "backend" / "alop-file" / "alop-file-server" / "src" / "main" / "resources" / "db" / "extensions" / "V100__durable_saga_tables.sql",
        ROOT / "backend" / "alop-file" / "alop-file-server" / "src" / "main" / "resources" / "db" / "extensions" / "V101__file_binding_unique.sql",
    ])
    integration_sql = read_sqls([flyway / "integration" / "V1__init.sql"])
    agreement_sql = read_sqls([
        flyway / "agreement" / "V1__init.sql",
        flyway / "agreement" / "V2__parking_vehicle_binding.sql",
        flyway / "agreement" / "V3__agreement_party_resource_transfer.sql",
        ROOT / "backend" / "alop-agreement" / "alop-agreement-server" / "src" / "main" / "resources" / "db" / "extensions" / "V100__sales_presale_extension.sql",
        ROOT / "backend" / "alop-agreement" / "alop-agreement-server" / "src" / "main" / "resources" / "db" / "extensions" / "V101__agreement_domain_extension.sql",
        ROOT / "backend" / "alop-agreement" / "alop-agreement-server" / "src" / "main" / "resources" / "db" / "extensions" / "V102__renewal_and_prelisting_bidding.sql",
        ROOT / "backend" / "alop-agreement" / "alop-agreement-server" / "src" / "main" / "resources" / "db" / "extensions" / "V103__durable_saga_tables.sql",
        flyway / "integration" / "V1__init.sql",
    ])
    invoice_sql = read_sqls([
        flyway / "invoice" / "V1__init.sql",
        flyway / "invoice" / "V2__invoice_email_delivery.sql",
        ROOT / "backend" / "alop-invoice" / "alop-invoice-server" / "src" / "main" / "resources" / "db" / "extensions" / "V100__tenant_invoice_provider_config.sql",
        ROOT / "backend" / "alop-invoice" / "alop-invoice-server" / "src" / "main" / "resources" / "db" / "extensions" / "V101__invoice_nuonuo_file_urls.sql",
        ROOT / "backend" / "alop-invoice" / "alop-invoice-server" / "src" / "main" / "resources" / "db" / "extensions" / "V102__durable_saga_tables.sql",
        flyway / "integration" / "V1__init.sql",
    ])
    workflow_sql = read_sqls([
        ROOT / "backend" / "alop-workflow" / "alop-workflow-server" / "src" / "main" / "resources" / "db" / "extensions" / "V100__workflow_domain_extension.sql",
        ROOT / "backend" / "alop-workflow" / "alop-workflow-server" / "src" / "main" / "resources" / "db" / "extensions" / "V101__durable_saga_tables.sql",
        ROOT / "backend" / "alop-workflow" / "alop-workflow-server" / "src" / "main" / "resources" / "db" / "extensions" / "V102__workflow_running_biz_unique.sql",
        flyway / "integration" / "V1__init.sql",
    ])
    operations_hr_sql = read_sqls([
        ROOT / "backend" / "alop-operations" / "alop-operations-server" / "src" / "main" / "resources" / "db" / "migration" / "V1__operations_schema.sql",
        ROOT / "backend" / "alop-operations" / "alop-operations-server" / "src" / "main" / "resources" / "db" / "extensions" / "V100__work_order_billing_and_dispatch.sql",
        ROOT / "backend" / "alop-operations" / "alop-operations-server" / "src" / "main" / "resources" / "db" / "extensions" / "V101__hr_leave_request.sql",
        ROOT / "backend" / "alop-operations" / "alop-operations-server" / "src" / "main" / "resources" / "db" / "extensions" / "V102__durable_saga_tables.sql",
        ROOT / "backend" / "alop-operations" / "alop-operations-server" / "src" / "main" / "resources" / "db" / "extensions" / "V103__work_order_dispatch_active_unique.sql",
        flyway / "integration" / "V1__init.sql",
    ])
    ap_sql = read_sqls([
        flyway / "ap" / "V1__init.sql",
        ROOT / "backend" / "alop-ap" / "alop-ap-server" / "src" / "main" / "resources" / "db" / "extensions" / "V100__sales_ap_extension.sql",
        ROOT / "backend" / "alop-ap" / "alop-ap-server" / "src" / "main" / "resources" / "db" / "extensions" / "V101__ap_payout_order_extension.sql",
        ROOT / "backend" / "alop-ap" / "alop-ap-server" / "src" / "main" / "resources" / "db" / "extensions" / "V102__durable_saga_tables.sql",
        flyway / "integration" / "V1__init.sql",
    ])
    owner_settlement_sql = read_sqls([
        flyway / "owner-settlement" / "V1__init.sql",
        ROOT / "backend" / "alop-owner-settlement" / "alop-owner-settlement-server" / "src" / "main" / "resources" / "db" / "extensions" / "V100__durable_saga_tables.sql",
        flyway / "integration" / "V1__init.sql",
    ])
    infra_geo_sql = read_sqls([
        ROOT / "backend" / "alop-infra" / "alop-infra-server" / "src" / "main" / "resources" / "db" / "extensions" / "V100__infra_domain_extension.sql",
        ROOT / "backend" / "alop-infra" / "alop-infra-server" / "src" / "main" / "resources" / "db" / "extensions" / "V101__tenant_geo_config.sql",
        ROOT / "backend" / "alop-infra" / "alop-infra-server" / "src" / "main" / "resources" / "db" / "extensions" / "V102__durable_saga_tables.sql",
    ])
    organization_sql = read_sqls([
        flyway / "organization" / "V1__init.sql",
        ROOT / "backend" / "alop-organization" / "alop-organization-server" / "src" / "main" / "resources" / "db" / "extensions" / "V100__membership_department_rel.sql",
        ROOT / "backend" / "alop-organization" / "alop-organization-server" / "src" / "main" / "resources" / "db" / "extensions" / "V101__durable_saga_tables.sql",
        ROOT / "backend" / "alop-organization" / "alop-organization-server" / "src" / "main" / "resources" / "db" / "extensions" / "V102__organization_concurrency_guards.sql",
    ])
    tax_sql = read_sqls([
        flyway / "tax" / "V1__init.sql",
        ROOT / "backend" / "alop-tax" / "alop-tax-server" / "src" / "main" / "resources" / "db" / "extensions" / "V100__sales_tax_extension.sql",
        ROOT / "backend" / "alop-tax" / "alop-tax-server" / "src" / "main" / "resources" / "db" / "extensions" / "V101__durable_saga_tables.sql",
        flyway / "integration" / "V1__init.sql",
    ])
    integration_domain_sql = read_sqls([
        flyway / "integration" / "V1__init.sql",
        ROOT / "backend" / "alop-integration" / "alop-integration-server" / "src" / "main" / "resources" / "db" / "extensions" / "V100__integration_domain_extension.sql",
        ROOT / "backend" / "alop-integration" / "alop-integration-server" / "src" / "main" / "resources" / "db" / "extensions" / "V101__durable_saga_tables.sql",
    ])

    seed_sql = f"""
CREATE DATABASE IF NOT EXISTS alop_iam CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
USE alop_iam;
{iam_sql}

INSERT IGNORE INTO platform_user (id, username, password_hash, status)
VALUES (1001, 'alice', '{PASS_BCRYPT_DEMO}', 'ACTIVE');
INSERT IGNORE INTO tenant_user_membership (id, tenant_id, user_id, display_name, status, version) VALUES
  (5001, 100, 1001, 'Alice Operations', 'ACTIVE', 0),
  (5002, 101, 1001, 'Alice Viewer', 'ACTIVE', 0);
INSERT IGNORE INTO role (id, tenant_id, role_code, role_name, status, risk_level) VALUES
  (3001, 100, 'TENANT_ADMIN', 'Tenant Administrator', 'ACTIVE', 1),
  (3002, 101, 'ASSET_VIEWER', 'Asset Viewer', 'ACTIVE', 1);
INSERT IGNORE INTO permission (id, permission_code, permission_name, module_code) VALUES
  (4001, 'asset:view', 'View Assets', 'asset'),
  (4002, 'asset:edit', 'Edit Assets', 'asset'),
  (4003, 'asset:approve', 'Approve Assets', 'asset'),
  (4004, 'reservation:create', 'Create Reservation', 'asset'),
  (4005, 'reservation:confirm', 'Confirm Reservation', 'asset'),
  (4006, 'agreement:create', 'Create Agreement', 'agreement'),
  (4007, 'billing:property-fee:manage', 'Manage Billing', 'billing'),
  (4061, 'billing:utility-tariff:manage', 'Manage Utility Tariffs', 'billing'),
  (4062, 'payment:view', 'View Payment Orders', 'payment'),
  (4063, 'payment:create', 'Create Payment Orders', 'payment'),
  (4064, 'payment:refund:apply', 'Apply Payment Refunds', 'payment'),
  (4065, 'payment:query-provider', 'Query Payment Provider', 'payment'),
  (4066, 'finance:manual-collection', 'Manual Collection & Allocation', 'finance'),
  (4067, 'finance:receivable:view', 'View Finance Receivables', 'finance'),
  (4008, 'tax:rule:view', 'View Tax Rules', 'tax'),
  (4009, 'organization:team:manage', 'Manage Org & Teams', 'organization'),
  (4010, 'tenant:user:manage', 'Manage Tenant Users', 'iam'),
  (4011, 'tenant:role:manage', 'Manage Tenant Roles', 'iam'),
  (4012, 'crm:lead:manage', 'Manage CRM Leads', 'crm'),
  (4013, 'crm:customer:view', 'View CRM Customers', 'crm'),
  (4014, 'crm:customer:edit', 'Edit CRM Customers', 'crm'),
  (4031, 'iam:user:read', 'Read IAM Users', 'iam'),
  (4032, 'iam:user:create', 'Create IAM Users', 'iam'),
  (4033, 'iam:user:update', 'Update IAM Users', 'iam'),
  (4034, 'iam:user:disable', 'Disable IAM Users', 'iam'),
  (4035, 'iam:role:read', 'Read IAM Roles', 'iam'),
  (4036, 'iam:role:create', 'Create IAM Roles', 'iam'),
  (4037, 'iam:role:update', 'Update IAM Roles', 'iam'),
  (4038, 'iam:permission:read', 'Read IAM Permissions', 'iam'),
  (4041, 'agreement:approve', 'Approve Agreement', 'agreement'),
  (4042, 'agreement:sign', 'Sign Agreement', 'agreement'),
  (4043, 'agreement:terminate', 'Terminate Agreement', 'agreement'),
  (4044, 'agreement:party:view', 'View Agreement Parties', 'agreement'),
  (4045, 'agreement:party:manage', 'Manage Agreement Parties', 'agreement'),
  (4046, 'agreement:party:change', 'Change Agreement Party', 'agreement'),
  (4047, 'agreement:resource-transfer:create', 'Create Resource Transfer', 'agreement'),
  (4048, 'agreement:resource-transfer:approve', 'Approve Resource Transfer', 'agreement'),
  (4049, 'parking:vehicle:bind', 'Bind Parking Vehicle', 'agreement'),
  (4050, 'invoice:apply', 'Apply Invoice', 'invoice'),
  (4051, 'invoice:red-flush', 'Red Flush Invoice', 'invoice'),
  (4052, 'invoice:email:send', 'Send Invoice Email', 'invoice'),
  (4053, 'invoice:email:view-history', 'View Invoice Email History', 'invoice');
INSERT IGNORE INTO role_permission (role_id, permission_id) VALUES
  (3001, 4001), (3001, 4002), (3001, 4003), (3001, 4004), (3001, 4005),
  (3001, 4006), (3001, 4007), (3001, 4008), (3001, 4009), (3001, 4010), (3001, 4011),
  (3001, 4012), (3001, 4013), (3001, 4014),
  (3001, 4031), (3001, 4032), (3001, 4033), (3001, 4034),
  (3001, 4035), (3001, 4036), (3001, 4037), (3001, 4038),
  (3001, 4041), (3001, 4042), (3001, 4043), (3001, 4044), (3001, 4045),
  (3001, 4046), (3001, 4047), (3001, 4048), (3001, 4049),
  (3001, 4050), (3001, 4051), (3001, 4052), (3001, 4053),
  (3001, 4061),
  (3001, 4062), (3001, 4063), (3001, 4064), (3001, 4065), (3001, 4066), (3001, 4067),
  (3002, 4001);
INSERT IGNORE INTO user_role (tenant_id, membership_id, role_id) VALUES
  (100, 5001, 3001),
  (101, 5002, 3002);

CREATE DATABASE IF NOT EXISTS alop_tenant CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
USE alop_tenant;
{tenant_sql}

INSERT IGNORE INTO tenant_package (id, package_code, package_name, status, capability_json)
VALUES (1, 'ENTERPRISE', 'Enterprise Edition', 'ACTIVE', '{{"features":["asset_ledger","billing_core"]}}');
INSERT IGNORE INTO tenant (id, tenant_create_request_id, tenant_code, tenant_name, tenant_type, status, package_id, version) VALUES
  (100, 'seed-req-100', 'acme', 'Acme Corp', 'ENTERPRISE', 'ACTIVE', 1, 0),
  (101, 'seed-req-101', 'beta', 'Beta Corp', 'ENTERPRISE', 'ACTIVE', 1, 0);

CREATE DATABASE IF NOT EXISTS alop_asset CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
USE alop_asset;
{asset_sql}

CREATE DATABASE IF NOT EXISTS alop_reservation CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
USE alop_reservation;
{reservation_sql}

CREATE DATABASE IF NOT EXISTS alop_crm CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
USE alop_crm;
{crm_sql}

CREATE DATABASE IF NOT EXISTS alop_billing CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
USE alop_billing;
{billing_sql}

CREATE DATABASE IF NOT EXISTS alop_payment CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
USE alop_payment;
{payment_sql}

CREATE DATABASE IF NOT EXISTS alop_finance CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
USE alop_finance;
{finance_sql}

CREATE DATABASE IF NOT EXISTS alop_notification CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
USE alop_notification;
{notification_sql}
INSERT INTO notification_provider_config
  (id, tenant_id, channel, provider_mode, provider_code, sender_identity, credential_ref, callback_secret_ref, status, version, created_at, updated_at)
VALUES
  (1, 100, 'SMS', 'PLATFORM_MANAGED', 'aliyun', 'ALOP-LOCAL', 'secret://local/aliyun-sms', 'secret://local/aliyun-sms-cb', 'ACTIVE', 0, NOW(3), NOW(3))
ON DUPLICATE KEY UPDATE status = 'ACTIVE';

CREATE DATABASE IF NOT EXISTS alop_search CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
USE alop_search;
CREATE TABLE IF NOT EXISTS search_document (
  id BIGINT PRIMARY KEY,
  tenant_id BIGINT NOT NULL,
  doc_type VARCHAR(64) NOT NULL,
  doc_id BIGINT NOT NULL,
  title VARCHAR(512) NOT NULL,
  keywords TEXT NULL,
  status VARCHAR(32) NOT NULL DEFAULT 'ACTIVE',
  source_event_id VARCHAR(64) NULL,
  source_version BIGINT NOT NULL DEFAULT 0,
  updated_at TIMESTAMP(3) NOT NULL,
  UNIQUE KEY uk_search_doc (tenant_id, doc_type, doc_id),
  KEY idx_search_doc_tenant_type (tenant_id, doc_type, status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
{search_ext_sql}
{integration_sql}

CREATE DATABASE IF NOT EXISTS alop_agreement CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
USE alop_agreement;
{agreement_sql}

CREATE DATABASE IF NOT EXISTS alop_invoice CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
USE alop_invoice;
{invoice_sql}

CREATE DATABASE IF NOT EXISTS alop_workflow CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
USE alop_workflow;
CREATE TABLE IF NOT EXISTS workflow_instance (
  id BIGINT PRIMARY KEY,
  tenant_id BIGINT NOT NULL,
  instance_id VARCHAR(128) NOT NULL,
  process_key VARCHAR(128) NOT NULL,
  process_version INT NOT NULL,
  business_type VARCHAR(64) NOT NULL,
  business_id BIGINT NOT NULL,
  starter_id BIGINT NOT NULL,
  status VARCHAR(32) NOT NULL,
  variables_json TEXT NOT NULL,
  version INT NOT NULL,
  started_at TIMESTAMP NOT NULL,
  completed_at TIMESTAMP NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
CREATE TABLE IF NOT EXISTS workflow_task (
  id BIGINT PRIMARY KEY,
  tenant_id BIGINT NOT NULL,
  workflow_instance_id BIGINT NOT NULL,
  task_key VARCHAR(64) NOT NULL,
  task_name VARCHAR(128) NOT NULL,
  assignee_role VARCHAR(64) NOT NULL,
  assignee_id BIGINT NULL,
  status VARCHAR(32) NOT NULL,
  decision VARCHAR(32) NULL,
  comment VARCHAR(512) NULL,
  version INT NOT NULL,
  created_at TIMESTAMP NOT NULL,
  completed_at TIMESTAMP NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
{workflow_sql}

CREATE DATABASE IF NOT EXISTS alop_operations CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
USE alop_operations;
{operations_hr_sql}

CREATE DATABASE IF NOT EXISTS alop_infra CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
USE alop_infra;
CREATE TABLE IF NOT EXISTS system_config (
  id BIGINT PRIMARY KEY,
  tenant_id BIGINT NOT NULL,
  config_key VARCHAR(128) NOT NULL,
  config_value VARCHAR(1024),
  value_type VARCHAR(32) NOT NULL,
  status VARCHAR(32) NOT NULL,
  version INT NOT NULL,
  updated_at TIMESTAMP NOT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
CREATE TABLE IF NOT EXISTS system_dict (
  id BIGINT PRIMARY KEY,
  tenant_id BIGINT NOT NULL,
  dict_type VARCHAR(64) NOT NULL,
  item_code VARCHAR(64) NOT NULL,
  item_label VARCHAR(128) NOT NULL,
  sort_order INT NOT NULL,
  status VARCHAR(32) NOT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
CREATE TABLE IF NOT EXISTS secret_ref (
  id BIGINT PRIMARY KEY,
  tenant_id BIGINT NOT NULL,
  secret_key VARCHAR(128) NOT NULL,
  provider VARCHAR(64) NOT NULL,
  vault_path VARCHAR(255) NOT NULL,
  key_version INT NOT NULL,
  masked_preview VARCHAR(64),
  status VARCHAR(32) NOT NULL,
  version INT NOT NULL,
  updated_at TIMESTAMP NOT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
{infra_geo_sql}

CREATE DATABASE IF NOT EXISTS alop_organization CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
USE alop_organization;
{organization_sql}

CREATE DATABASE IF NOT EXISTS alop_tax CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
USE alop_tax;
{tax_sql}

CREATE DATABASE IF NOT EXISTS alop_file CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
USE alop_file;
CREATE TABLE IF NOT EXISTS tenant_storage_quota (
  tenant_id BIGINT PRIMARY KEY,
  max_storage_bytes BIGINT NOT NULL,
  used_storage_bytes BIGINT NOT NULL,
  version INT NOT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
CREATE TABLE IF NOT EXISTS file_object (
  id BIGINT PRIMARY KEY,
  tenant_id BIGINT NOT NULL,
  object_key VARCHAR(255) NOT NULL,
  bucket VARCHAR(64) NOT NULL,
  original_name VARCHAR(255) NOT NULL,
  content_type VARCHAR(128) NOT NULL,
  size_bytes BIGINT NOT NULL,
  sha256 VARCHAR(128),
  virus_scan_status VARCHAR(32) NOT NULL,
  status VARCHAR(32) NOT NULL,
  uploaded_by BIGINT NOT NULL,
  version INT NOT NULL,
  created_at TIMESTAMP NOT NULL,
  updated_at TIMESTAMP NOT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
CREATE TABLE IF NOT EXISTS file_binding (
  id BIGINT PRIMARY KEY,
  tenant_id BIGINT NOT NULL,
  file_id BIGINT NOT NULL,
  business_type VARCHAR(64) NOT NULL,
  business_id BIGINT NOT NULL,
  tag VARCHAR(64) NOT NULL,
  bound_by BIGINT NOT NULL,
  created_at TIMESTAMP NOT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
{file_ext_sql}

CREATE DATABASE IF NOT EXISTS alop_integration CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
USE alop_integration;
{integration_domain_sql}

CREATE DATABASE IF NOT EXISTS alop_ap CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
USE alop_ap;
{ap_sql}

CREATE DATABASE IF NOT EXISTS alop_owner_settlement CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
USE alop_owner_settlement;
{owner_settlement_sql}
"""
    (GEN_DIR / "init.sql").write_text(seed_sql, encoding="utf-8")
    print(f"[SQL] Built multi-schema init.sql under {GEN_DIR / 'init.sql'}")


def build_artifacts() -> None:
    mvn_exe = "mvn.cmd" if os.name == "nt" else "mvn"
    npm_exe = "npm.cmd" if os.name == "nt" else "npm"
    run([
        mvn_exe, "-f", "backend/pom.xml",
        "-pl",
        "alop-gateway,alop-iam/alop-iam-server,alop-tenant/alop-tenant-server,"
        "alop-asset/alop-asset-server,alop-reservation/alop-reservation-server,"
        "alop-crm/alop-crm-server,alop-billing/alop-billing-server,"
        "alop-payment/alop-payment-server,alop-notification/alop-notification-server,"
        "alop-workflow/alop-workflow-server,alop-agreement/alop-agreement-server,"
        "alop-invoice/alop-invoice-server,alop-operations/alop-operations-server,"
        "alop-infra/alop-infra-server,alop-organization/alop-organization-server,"
        "alop-tax/alop-tax-server,alop-file/alop-file-server,"
        "alop-integration/alop-integration-server,"
        "alop-search/alop-search-server",
        "-am", "package", "-DskipTests", "-Dmaven.compiler.useIncrementalCompilation=false", "-B",
    ])
    run([npm_exe, "run", "build"], cwd=ROOT / "alop-admin-web")
    run([npm_exe, "run", "build:h5"], cwd=ROOT / "alop-miniapp")


def http_json(url: str, method: str = "GET", payload: dict | None = None, headers: dict | None = None) -> tuple[int, dict]:
    req_headers = {"Content-Type": "application/json"}
    if headers:
        req_headers.update(headers)
    data = json.dumps(payload).encode("utf-8") if payload is not None else None
    req = urllib.request.Request(url, data=data, headers=req_headers, method=method)
    try:
        with urllib.request.urlopen(req, timeout=10) as resp:
            return resp.status, json.loads(resp.read().decode("utf-8"))
    except urllib.error.HTTPError as err:
        return err.code, json.loads(err.read().decode("utf-8"))


def http_raw(url: str, raw_body: bytes, headers: dict | None = None, method: str = "POST") -> tuple[int, dict]:
    req_headers = {"Content-Type": "application/json"}
    if headers:
        req_headers.update(headers)
    req = urllib.request.Request(url, data=raw_body, headers=req_headers, method=method)
    try:
        with urllib.request.urlopen(req, timeout=10) as resp:
            return resp.status, json.loads(resp.read().decode("utf-8"))
    except urllib.error.HTTPError as err:
        return err.code, json.loads(err.read().decode("utf-8"))


def hmac_sha256_hex(secret: str, raw_body: bytes) -> str:
    return hmac.new(secret.encode("utf-8"), raw_body, hashlib.sha256).hexdigest()


def wait_and_verify_e2e(
    admin_url: str = "http://127.0.0.1:5173",
    miniapp_url: str = "http://127.0.0.1:5174",
    gateway_url: str = "http://127.0.0.1:48080",
    payment_cb_secret: str = "",
    notification_cb_secret: str = "",
) -> None:
    deadline = time.time() + 120
    last_err = None
    while time.time() < deadline:
        try:
            with urllib.request.urlopen(f"{admin_url}/", timeout=3) as r1, \
                 urllib.request.urlopen(f"{miniapp_url}/", timeout=3) as r2:
                if r1.status == 200 and r2.status == 200:
                    code, jwks = http_json(f"{admin_url}/.well-known/jwks.json")
                    if code == 200 and jwks.get("keys"):
                        break
        except Exception as ex:  # noqa: BLE001
            last_err = ex
        time.sleep(2)
    else:
        raise RuntimeError(f"Local stack did not become ready in time: {last_err}")

    # 1. Admin Web Login -> /me -> Create Draft Asset -> Create Rentable ResourceUnit -> Submit Asset
    code, login = 0, {}
    for _ in range(5):
        code, login = http_json(f"{admin_url}/api/admin/v1/auth/login", method="POST",
                                payload={"account": "alice", "password": "DemoPass#2026"})
        if code != 503:
            break
        time.sleep(2)
    assert code == 200 and login.get("code") == "0", f"Admin login failed: {code} {login}"
    admin_token = login["data"]["token"]
    tenant_id = login["data"]["memberships"][0]["tenantId"]
    assert tenant_id == 100

    admin_headers = {"Authorization": f"Bearer {admin_token}", "X-Tenant-Id": str(tenant_id)}
    code, me = http_json(f"{admin_url}/api/admin/v1/auth/me", headers=admin_headers)
    assert code == 200 and "asset:edit" in me["data"]["permissions"], f"/me failed: {code} {me}"

    ts = int(time.time())
    asset_code = f"E2E-{ts}"
    code, created = http_json(f"{admin_url}/api/admin/v1/assets", method="POST", headers=admin_headers,
                              payload={
                                  "assetCode": asset_code,
                                  "assetName": "Docker E2E Tower",
                                  "assetType": "OFFICE",
                                  "ownershipType": "OWNED",
                                  "operationMode": "SELF_OPERATED",
                              })
    assert code == 200 and created["data"]["status"] == "DRAFT", f"Create asset failed: {code} {created}"
    asset_id = created["data"]["id"]

    res_code = f"SUITE-{ts}"
    code, res_unit = http_json(f"{admin_url}/api/admin/v1/resources", method="POST", headers=admin_headers,
                               payload={
                                   "assetId": asset_id,
                                   "resourceCode": res_code,
                                   "resourceName": f"E2E Suite {ts}",
                                   "resourceType": "OFFICE_UNIT",
                                   "area": 180.5,
                                   "capacity": 20,
                                   "rentable": True,
                                   "sellable": False,
                               })
    assert code == 200 and (res_unit["data"].get("resourceUnitId") or res_unit["data"].get("id")), f"Create resource failed: {code} {res_unit}"
    resource_unit_id = res_unit["data"].get("resourceUnitId") or res_unit["data"]["id"]

    code, submitted = http_json(f"{admin_url}/api/admin/v1/assets/{asset_id}/submit?version=0",
                                method="POST", headers=admin_headers)
    assert code == 200 and submitted["data"]["status"] == "ACTIVE", f"Submit asset failed: {code} {submitted}"

    # 2. MiniApp H5 (5174) -> /api/app/v1/** C-Portal Real Flow (IAM -> Asset -> CRM -> Reservation -> Billing)
    # 2a. Negative security checks: fail-closed passwordless OAuth code & unauthenticated / cross-tenant /api/app/v1/**
    code, oauth_resp = http_json(f"{miniapp_url}/api/app/v1/auth/login", method="POST",
                                 payload={"code": "unverified-mini-code"})
    assert code == 501 and oauth_resp.get("code") == "OAUTH_PROVIDER_NOT_CONFIGURED", (
        f"Expected 501 OAUTH_PROVIDER_NOT_CONFIGURED for passwordless code login, got {code} {oauth_resp}"
    )
    code, unauth_res = http_json(f"{miniapp_url}/api/app/v1/resources",
                                 headers={"X-Tenant-Id": str(tenant_id), "X-User-Id": "1001"})
    assert code == 401, f"Expected 401 for unauthenticated /api/app/v1/resources, got {code} {unauth_res}"
    code, unauth_me = http_json(f"{miniapp_url}/api/app/v1/me",
                                headers={"X-Tenant-Id": str(tenant_id)})
    assert code == 401, f"Expected 401 for unauthenticated /api/app/v1/me, got {code} {unauth_me}"

    code, app_login = http_json(f"{miniapp_url}/api/app/v1/auth/login", method="POST",
                                payload={"account": "alice", "password": "DemoPass#2026"})
    assert code == 200 and app_login.get("code") == "0", f"App login failed: {code} {app_login}"
    app_token = app_login["data"]["token"]
    app_headers = {"Authorization": f"Bearer {app_token}", "X-Tenant-Id": str(tenant_id)}

    code, app_me = http_json(f"{miniapp_url}/api/app/v1/me", headers=app_headers)
    assert code == 200 and app_me.get("code") == "0", f"App /me failed: {code} {app_me}"

    code, cross_tenant = http_json(f"{miniapp_url}/api/app/v1/resources",
                                   headers={"Authorization": f"Bearer {app_token}", "X-Tenant-Id": "101"})
    assert code == 403, f"Expected 403 for cross-tenant X-Tenant-Id mismatch, got {code} {cross_tenant}"

    code, app_res = http_json(f"{miniapp_url}/api/app/v1/resources", headers=app_headers)
    assert code == 200 and any(r["resourceCode"] == res_code for r in app_res["data"]), f"App resources failed: {code} {app_res}"

    code, viewing = http_json(f"{miniapp_url}/api/app/v1/viewings", method="POST", headers=app_headers,
                              payload={"intentionLevel": "HIGH", "resourceUnitIds": [resource_unit_id]})
    assert code == 200 and viewing["data"]["status"] == "BOOKED", f"App viewing create failed: {code} {viewing}"

    # Seed an active offering for the freshly created resource_unit so authoritative asset verification succeeds
    offering_sql = (
        f"INSERT INTO alop_asset.offering "
        f"(id, tenant_id, offering_code, resource_unit_id, offering_name, offering_type, pricing_model, "
        f"currency, base_price, guidance_price, minimum_price, valid_from, valid_to, status, version) "
        f"VALUES (1, {tenant_id}, 'OFF-E2E-{ts}', {resource_unit_id}, 'E2E Lease Offering', 'LEASE', 'MONTHLY', "
        f"'CNY', 8000.00, 8000.00, 7000.00, '2026-01-01 00:00:00', '2028-01-01 00:00:00', 'ACTIVE', 0) "
        f"ON DUPLICATE KEY UPDATE resource_unit_id = VALUES(resource_unit_id), "
        f"offering_code = VALUES(offering_code), status = 'ACTIVE';"
    )
    subprocess.run(
        ["docker", "exec", "-i", f"{PROJECT_NAME}-mysql-1", "sh", "-c",
         'mysql -uroot -p"$MYSQL_ROOT_PASSWORD"'],
        input=offering_sql.encode("utf-8"),
        check=True,
    )

    code, resv = http_json(f"{miniapp_url}/api/app/v1/reservations", method="POST", headers=app_headers,
                           payload={
                               "quotationVersionId": 1,
                               "holdMinutes": 120,
                               "items": [{
                                   "resourceUnitId": resource_unit_id,
                                   "offeringId": 1,
                                   "startTime": "2026-12-20T00:00:00Z",
                                   "endTime": "2027-01-20T00:00:00Z",
                                   "quotedPrice": 8000,
                                   "conflictPeerResourceIds": [],
                               }],
                           })
    assert code == 200 and resv["data"]["status"] == "HELD", f"App reservation failed: {code} {resv}"

    code, bills = http_json(f"{miniapp_url}/api/app/v1/bills/me", headers=app_headers)
    assert code == 200 and isinstance(bills["data"], list), f"App bills/me failed: {code} {bills}"

    # 3. Payment & Notification HMAC webhook boundary E2E (through Nginx/Gateway -> exact public-paths -> HMAC verifier)
    code, unauth_pay = http_json(f"{admin_url}/api/admin/v1/payments")
    assert code == 401, f"Expected 401 for unauthenticated /api/admin/v1/payments, got {code} {unauth_pay}"
    code, unauth_app_pay = http_json(f"{miniapp_url}/api/app/v1/payments/PAY-MISSING")
    assert code == 401, f"Expected 401 for unauthenticated /api/app/v1/payments/PAY-MISSING, got {code} {unauth_app_pay}"

    pay_body = json.dumps({
        "paymentNo": "PAY-NONEXISTENT-E2E",
        "channelTradeNo": "WX-E2E-1",
        "amount": 100.00,
        "currency": "CNY",
        "signatureValid": True,
    }).encode("utf-8")
    code, pay_no_sig = http_raw(f"{admin_url}/api/callback/v1/payments/wechat", pay_body)
    assert code == 403 and pay_no_sig.get("code") == "INVALID_SIGNATURE", f"Payment missing sig: {code} {pay_no_sig}"
    code, pay_bad_sig = http_raw(f"{admin_url}/api/callback/v1/payments/wechat", pay_body,
                                 headers={"X-Callback-Signature": "deadbeef"})
    assert code == 403 and pay_bad_sig.get("code") == "INVALID_SIGNATURE", f"Payment bad sig: {code} {pay_bad_sig}"
    pay_sig = hmac_sha256_hex(payment_cb_secret, pay_body)
    code, pay_ok_sig = http_raw(f"{admin_url}/api/callback/v1/payments/wechat", pay_body,
                                headers={"X-Callback-Signature": pay_sig})
    assert code == 404 and pay_ok_sig.get("code") == "PAYMENT_RESOURCE_NOT_FOUND", (
        f"Expected 404 PAYMENT_RESOURCE_NOT_FOUND after valid HMAC, got {code} {pay_ok_sig}"
    )

    notif_provider_sql = (
        "INSERT INTO alop_notification.notification_provider_config "
        "(id, tenant_id, channel, provider_mode, provider_code, sender_identity, credential_ref, callback_secret_ref, status, version, created_at, updated_at) "
        "VALUES (1, 100, 'SMS', 'PLATFORM_MANAGED', 'aliyun', 'ALOP-LOCAL', 'secret://local/aliyun-sms', 'secret://local/aliyun-sms-cb', 'ACTIVE', 0, NOW(3), NOW(3)) "
        "ON DUPLICATE KEY UPDATE status = 'ACTIVE';"
    )
    subprocess.run(
        ["docker", "exec", "-i", f"{PROJECT_NAME}-mysql-1", "sh", "-c",
         'mysql -uroot -p"$MYSQL_ROOT_PASSWORD"'],
        input=notif_provider_sql.encode("utf-8"),
        check=True,
    )

    notif_body = json.dumps({
        "providerMessageId": "MSG-NONEXISTENT-E2E",
        "status": "DELIVERED",
    }).encode("utf-8")
    code, notif_no_sig = http_raw(f"{gateway_url}/callbacks/notification/sms/aliyun", notif_body)
    assert code == 403 and notif_no_sig.get("code") == "INVALID_SIGNATURE", f"Notif missing sig: {code} {notif_no_sig}"
    notif_sig = hmac_sha256_hex(notification_cb_secret, notif_body)
    code, notif_ok_sig = http_raw(f"{gateway_url}/callbacks/notification/sms/aliyun", notif_body,
                                  headers={"X-Callback-Signature": notif_sig})
    assert code == 200, f"Expected 200 after valid notification HMAC, got {code} {notif_ok_sig}"

    print(
        f"[E2E PASS] Admin={admin_url} assetId={asset_id} resourceUnitId={resource_unit_id} | "
        f"MiniApp={miniapp_url} viewing={viewing['data']['viewingNo']} reservation={resv['data']['reservationNo']} | "
        f"Webhooks=HMAC(payment=403/403/404, notification=403/200)"
    )


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--prepare-only", action="store_true", help="Generate certs & init SQL without docker compose up")
    parser.add_argument("--skip-build", action="store_true", help="Skip Maven/Vite builds")
    parser.add_argument("--verify", action="store_true", help="Verify full HTTP E2E after up")
    parser.add_argument("--browser-e2e", action="store_true", help="Run real headless Chrome UI E2E against 5173 & 5174")
    parser.add_argument("--nacos-rpc", action="store_true", help="Enable Nacos service discovery, Sentinel governance, and Dubbo 3 Triple RPC")
    parser.add_argument("--down", action="store_true", help="Tear down local compose stack and volumes")
    args = parser.parse_args()

    if args.down:
        run(["docker", "compose", "-p", PROJECT_NAME, "-f", str(COMPOSE_FILE), "down", "-v"], check=False)
        return 0

    generate_certs()
    generate_init_sql()
    if args.prepare_only:
        return 0

    if not args.skip_build:
        build_artifacts()

    compose_env = os.environ.copy()
    pay_cb_secret = compose_env.get("ALOP_LOCAL_PAYMENT_CALLBACK_SECRET") or secrets.token_hex(16)
    notif_cb_secret = compose_env.get("ALOP_LOCAL_NOTIFICATION_CALLBACK_SECRET") or secrets.token_hex(16)
    compose_env["ALOP_LOCAL_PAYMENT_CALLBACK_SECRET"] = pay_cb_secret
    compose_env["ALOP_LOCAL_NOTIFICATION_CALLBACK_SECRET"] = notif_cb_secret
    compose_env["ALOP_LOCAL_INTERNAL_AUTH_TOKEN"] = compose_env.get("ALOP_LOCAL_INTERNAL_AUTH_TOKEN") or secrets.token_hex(32)
    if args.nacos_rpc:
        compose_env["ALOP_LOCAL_NACOS_ENABLED"] = "true"
        compose_env["ALOP_LOCAL_SENTINEL_ENABLED"] = "true"
        compose_env["ALOP_LOCAL_RPC_ENABLED"] = "true"
        compose_env["ALOP_LOCAL_GATEWAY_PROFILE"] = "nacos"
        compose_env["ALOP_LOCAL_INTERNAL_ZONE_ENABLED"] = compose_env.get("ALOP_LOCAL_INTERNAL_ZONE_ENABLED", "true")

    compose_base = ["docker", "compose", "-p", PROJECT_NAME, "-f", str(COMPOSE_FILE)]
    env_file = COMPOSE_DIR / ".env"
    if env_file.exists():
        compose_base.extend(["--env-file", str(env_file)])

    if args.nacos_rpc:
        # Stage 1: boot Nacos + Sentinel Dashboard first so registry and Sentinel JSON rules are ready before Java services boot
        run(compose_base + ["up", "-d", "nacos", "sentinel-dashboard"], env=compose_env)
        nacos_ready = False
        for _ in range(60):
            try:
                with urllib.request.urlopen("http://127.0.0.1:8848/nacos/v1/console/health/readiness", timeout=3) as r:
                    if r.status == 200 and "OK" in r.read().decode("utf-8", errors="ignore"):
                        nacos_ready = True
                        break
            except Exception:
                pass
            time.sleep(2)
        if nacos_ready:
            run([sys.executable, str(ROOT / "scripts" / "seed_nacos_sentinel_rules.py"), "--nacos-url", "http://127.0.0.1:8848"])
        else:
            print("[WARN] Nacos did not report readiness within 120s; continuing startup anyway")
        # Stage 2: bring up remaining services without recreating Nacos (preserving seeded Sentinel rules)
        run(compose_base + ["up", "-d"], env=compose_env)
    else:
        run(compose_base + ["up", "-d", "--force-recreate"], env=compose_env)
    if args.verify or args.browser_e2e:
        wait_and_verify_e2e(payment_cb_secret=pay_cb_secret, notification_cb_secret=notif_cb_secret)
    if args.browser_e2e:
        run(["node", str(ROOT / "scripts" / "browser_e2e_cdp.mjs")])
    return 0


if __name__ == "__main__":
    sys.exit(main())
