"""Real MySQL 8 + RabbitMQ Docker verification runner for ALOP provisioning integration tests.

Starts disposable loopback-only MySQL 8 and RabbitMQ containers, applies frozen V1 and
versioned V2 Flyway migrations in dependency order across separate schemas, runs Maven
Surefire integration tests under alop-test-support, and always removes all temporary
containers and anonymous volumes before exiting.
"""

from __future__ import annotations

import os
import secrets
import shutil
import socket
import subprocess
import sys
import time
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
FLYWAY_ROOT = ROOT / "spec" / "alop-v7.0" / "03-database" / "flyway"

DEFAULT_MYSQL_CANDIDATES = ("mysql:8.4", "mysql:8.0")
DEFAULT_RABBIT_CANDIDATES = ("rabbitmq:3.13-management-alpine", "rabbitmq:3.13-alpine")
DEFAULT_REDIS_CANDIDATES = ("redis:7-alpine", "redis:7")

SCHEMA_MIGRATIONS = {
    "alop_schema_it": [
        FLYWAY_ROOT / "iam" / "V1__init.sql",
        FLYWAY_ROOT / "iam" / "V2__platform_authorization.sql",
        FLYWAY_ROOT / "iam" / "V3__platform_tenant_lifecycle_permissions.sql",
        FLYWAY_ROOT / "iam" / "V4__iam_signing_key.sql",
        ROOT / "backend" / "alop-iam" / "alop-iam-server" / "src" / "main" / "resources" / "db" / "extensions" / "V103__iam_role_version.sql",
        FLYWAY_ROOT / "tenant" / "V1__init.sql",
        FLYWAY_ROOT / "tenant" / "V2__tenant_create_request_id.sql",
        FLYWAY_ROOT / "reservation" / "V1__init.sql",
        FLYWAY_ROOT / "agreement" / "V1__init.sql",
        FLYWAY_ROOT / "billing" / "V1__init.sql",
        FLYWAY_ROOT / "payment" / "V1__init.sql",
        FLYWAY_ROOT / "payment" / "V2__payment_domain_hardening.sql",
        ROOT / "backend" / "alop-payment" / "alop-payment-server" / "src" / "main" / "resources" / "db" / "extensions" / "V103__payment_tx_notnull_unique.sql",
        FLYWAY_ROOT / "finance" / "V1__init.sql",
        FLYWAY_ROOT / "finance" / "V2__refund_amount_reservation.sql",
        ROOT / "backend" / "alop-finance" / "alop-finance-server" / "src" / "main" / "resources" / "db" / "extensions" / "V101__durable_saga_tables.sql",
        ROOT / "backend" / "alop-finance" / "alop-finance-server" / "src" / "main" / "resources" / "db" / "extensions" / "V102__finance_allocation_quota_reservation.sql",
        FLYWAY_ROOT / "integration" / "V1__init.sql",
    ],
    "alop_tenant_it": [
        FLYWAY_ROOT / "tenant" / "V1__init.sql",
        FLYWAY_ROOT / "tenant" / "V2__tenant_create_request_id.sql",
        FLYWAY_ROOT / "reservation" / "V1__init.sql",
        FLYWAY_ROOT / "agreement" / "V1__init.sql",
        FLYWAY_ROOT / "billing" / "V1__init.sql",
        FLYWAY_ROOT / "payment" / "V1__init.sql",
        FLYWAY_ROOT / "payment" / "V2__payment_domain_hardening.sql",
        ROOT / "backend" / "alop-payment" / "alop-payment-server" / "src" / "main" / "resources" / "db" / "extensions" / "V103__payment_tx_notnull_unique.sql",
        FLYWAY_ROOT / "finance" / "V1__init.sql",
        FLYWAY_ROOT / "finance" / "V2__refund_amount_reservation.sql",
        ROOT / "backend" / "alop-finance" / "alop-finance-server" / "src" / "main" / "resources" / "db" / "extensions" / "V101__durable_saga_tables.sql",
        ROOT / "backend" / "alop-finance" / "alop-finance-server" / "src" / "main" / "resources" / "db" / "extensions" / "V102__finance_allocation_quota_reservation.sql",
        FLYWAY_ROOT / "integration" / "V1__init.sql",
    ],
    "alop_iam_it": [
        FLYWAY_ROOT / "iam" / "V1__init.sql",
        FLYWAY_ROOT / "iam" / "V2__platform_authorization.sql",
        FLYWAY_ROOT / "iam" / "V3__platform_tenant_lifecycle_permissions.sql",
        FLYWAY_ROOT / "iam" / "V4__iam_signing_key.sql",
        ROOT / "backend" / "alop-iam" / "alop-iam-server" / "src" / "main" / "resources" / "db" / "extensions" / "V103__iam_role_version.sql",
        FLYWAY_ROOT / "integration" / "V1__init.sql",
    ],
}

INTEGRATION_TESTS = [
    "IntegrationTenantCreateIT",
    "IntegrationIamTenantProvisioningIT",
    "IntegrationIamMembershipIT",
    "IntegrationIamAuthAndJwksIT",
    "IntegrationIamPlatformAuthorizationIT",
    "IntegrationTenantLifecycleAndAdmissionIT",
    "IntegrationTenantProvisioningIT",
    "IntegrationRedisConcurrencyIT",
    "ReservationConcurrencyIT",
    "PaymentCallbackConcurrencyIT",
    "FinanceAllocationConcurrencyIT",
    "BusinessClosureSagaIT",
    "InvoiceQuotaConcurrencyIT",
    "DurableSagaFaultInjectionIT",
]


def run(cmd: list[str], *, input_text: str | None = None, check: bool = True, capture: bool = True) -> subprocess.CompletedProcess:
    return subprocess.run(
        cmd,
        cwd=ROOT,
        input=input_text,
        text=True,
        encoding="utf-8",
        capture_output=capture,
        check=check,
    )


def mapped_port(container: str, container_port: str) -> int:
    result = run(["docker", "port", container, container_port])
    first_line = result.stdout.strip().splitlines()[0].strip()
    return int(first_line.rsplit(":", 1)[1])


def wait_for_mysql(container: str, password: str, timeout_seconds: int = 90) -> None:
    deadline = time.time() + timeout_seconds
    while time.time() < deadline:
        probe = run(
            ["docker", "exec", container, "mysqladmin", "ping", "-h", "127.0.0.1", "-uroot", f"-p{password}", "--silent"],
            check=False,
        )
        if probe.returncode == 0:
            check_sql = run(
                ["docker", "exec", container, "mysql", "-h", "127.0.0.1", "-uroot", f"-p{password}", "-e", "SELECT 1"],
                check=False,
            )
            if check_sql.returncode == 0:
                return
        time.sleep(1.5)
    raise RuntimeError(f"MySQL container {container} did not become ready within {timeout_seconds}s")


def wait_for_rabbit(container: str, port: int, timeout_seconds: int = 90) -> None:
    deadline = time.time() + timeout_seconds
    while time.time() < deadline:
        probe = run(["docker", "exec", container, "rabbitmq-diagnostics", "-q", "check_running"], check=False)
        if probe.returncode == 0:
            try:
                with socket.create_connection(("127.0.0.1", port), timeout=2):
                    return
            except OSError:
                pass
        time.sleep(1.5)
    raise RuntimeError(f"RabbitMQ container {container} did not become ready within {timeout_seconds}s")


def wait_for_redis(container: str, port: int, timeout_seconds: int = 60) -> None:
    deadline = time.time() + timeout_seconds
    while time.time() < deadline:
        probe = run(["docker", "exec", container, "redis-cli", "ping"], check=False)
        if probe.returncode == 0 and "PONG" in probe.stdout:
            try:
                with socket.create_connection(("127.0.0.1", port), timeout=2):
                    return
            except OSError:
                pass
        time.sleep(1.0)
    raise RuntimeError(f"Redis container {container} did not become ready within {timeout_seconds}s")


def apply_migrations(mysql_container: str, password: str) -> None:
    for schema, migration_files in SCHEMA_MIGRATIONS.items():
        run(
            [
                "docker", "exec", "-i", mysql_container,
                "mysql", "-h", "127.0.0.1", "-uroot", f"-p{password}",
            ],
            input_text=f"CREATE DATABASE `{schema}` CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;\n",
        )
        for sql_file in migration_files:
            if not sql_file.is_file():
                raise FileNotFoundError(f"Missing migration file: {sql_file}")
            sql_text = sql_file.read_text(encoding="utf-8")
            run(
                [
                    "docker", "exec", "-i", mysql_container,
                    "mysql", "-h", "127.0.0.1", "-uroot", f"-p{password}", schema,
                ],
                input_text=sql_text,
            )
            print(f"[MIGRATE] {schema} <- {sql_file.relative_to(ROOT)}", flush=True)


def verify_cleanup(containers: list[str]) -> None:
    for name in containers:
        run(["docker", "rm", "-f", "-v", name], check=False)
    check = run(["docker", "ps", "-a", "--format", "{{.Names}}"], check=False)
    remaining = [line for line in check.stdout.splitlines() if line in containers]
    if remaining:
        raise RuntimeError(f"Leftover containers remain after cleanup: {remaining}")


def resolve_image(env_var: str, candidates: tuple[str, ...]) -> str:
    override = os.environ.get(env_var, "").strip()
    if override:
        return override
    cached = run(["docker", "images", "--format", "{{.Repository}}:{{.Tag}}"], check=False)
    local_tags = set(cached.stdout.splitlines()) if cached.returncode == 0 else set()
    for candidate in candidates:
        if candidate in local_tags:
            return candidate
    return candidates[0]


def main() -> int:
    mvn = shutil.which("mvn.cmd") or shutil.which("mvn")
    if not mvn:
        print("ERROR: mvn executable not found in PATH", file=sys.stderr)
        return 2

    docker_check = run(["docker", "info", "--format", "{{.ServerVersion}}"], check=False)
    if docker_check.returncode != 0:
        print("ERROR: Docker daemon is not reachable:\n" + docker_check.stderr.strip(), file=sys.stderr)
        return 2
    print(f"[DOCKER] Engine version: {docker_check.stdout.strip()}", flush=True)

    mysql_image = resolve_image("ALOP_MYSQL_IMAGE", DEFAULT_MYSQL_CANDIDATES)
    rabbit_image = resolve_image("ALOP_RABBIT_IMAGE", DEFAULT_RABBIT_CANDIDATES)
    redis_image = resolve_image("ALOP_REDIS_IMAGE", DEFAULT_REDIS_CANDIDATES)

    run_id = secrets.token_hex(4)
    mysql_container = f"alop-mysql-it-{run_id}"
    rabbit_container = f"alop-rabbit-it-{run_id}"
    redis_container = f"alop-redis-it-{run_id}"
    mysql_password = f"AlopIt_{secrets.token_hex(8)}"
    rabbit_user = "alop_it"
    rabbit_password = f"AlopMq_{secrets.token_hex(8)}"
    containers = [mysql_container, rabbit_container, redis_container]

    try:
        print(f"[START] {mysql_container} ({mysql_image})", flush=True)
        run([
            "docker", "run", "-d", "--name", mysql_container,
            "-p", "127.0.0.1::3306",
            "-e", f"MYSQL_ROOT_PASSWORD={mysql_password}",
            mysql_image,
            "--character-set-server=utf8mb4",
            "--collation-server=utf8mb4_0900_ai_ci",
            "--max-connections=1500",
        ])

        print(f"[START] {rabbit_container} ({rabbit_image})", flush=True)
        run([
            "docker", "run", "-d", "--name", rabbit_container,
            "-p", "127.0.0.1::5672",
            "-e", f"RABBITMQ_DEFAULT_USER={rabbit_user}",
            "-e", f"RABBITMQ_DEFAULT_PASS={rabbit_password}",
            rabbit_image,
        ])

        print(f"[START] {redis_container} ({redis_image})", flush=True)
        run([
            "docker", "run", "-d", "--name", redis_container,
            "-p", "127.0.0.1::6379",
            redis_image,
        ])

        wait_for_mysql(mysql_container, mysql_password)
        mysql_port = mapped_port(mysql_container, "3306/tcp")
        rabbit_port = mapped_port(rabbit_container, "5672/tcp")
        redis_port = mapped_port(redis_container, "6379/tcp")
        wait_for_rabbit(rabbit_container, rabbit_port)
        wait_for_redis(redis_container, redis_port)
        print(f"[READY] MySQL 127.0.0.1:{mysql_port} | RabbitMQ 127.0.0.1:{rabbit_port} | Redis 127.0.0.1:{redis_port}", flush=True)

        apply_migrations(mysql_container, mysql_password)

        jdbc_params = "useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC"
        mvn_args = [
            mvn, "-f", "backend/pom.xml",
            "-pl", "alop-framework/alop-test-support,alop-reservation/alop-reservation-server,alop-payment/alop-payment-server,alop-finance/alop-finance-server", "-am",
            f"-Dtest={','.join(INTEGRATION_TESTS)}",
            "-Dsurefire.failIfNoSpecifiedTests=false",
            f"-Dalop.mysql.jdbcUrl=jdbc:mysql://127.0.0.1:{mysql_port}/alop_schema_it?{jdbc_params}",
            f"-Dalop.mysql.tenantJdbcUrl=jdbc:mysql://127.0.0.1:{mysql_port}/alop_tenant_it?{jdbc_params}",
            f"-Dalop.mysql.iamJdbcUrl=jdbc:mysql://127.0.0.1:{mysql_port}/alop_iam_it?{jdbc_params}",
            f"-Dalop.mysql.password={mysql_password}",
            "-Dalop.rabbit.host=127.0.0.1",
            f"-Dalop.rabbit.port={rabbit_port}",
            f"-Dalop.rabbit.username={rabbit_user}",
            f"-Dalop.rabbit.password={rabbit_password}",
            "-Dalop.redis.host=127.0.0.1",
            f"-Dalop.redis.port={redis_port}",
            "-Dmaven.compiler.useIncrementalCompilation=false",
            "test", "-B",
        ]
        print("[MAVEN] Running integration tests:", ", ".join(INTEGRATION_TESTS), flush=True)
        if os.name == "nt":
            # Quote arguments with '&' or ',' so mvn.cmd (cmd.exe) never splits JDBC query strings.
            quoted = [f'"{a}"' if any(c in a for c in ' &,;=') else a for a in mvn_args]
            result = subprocess.run(" ".join(quoted), cwd=ROOT, check=False)
        else:
            result = run(mvn_args, check=False, capture=False)
        if result.returncode != 0:
            print(f"[FAIL] Maven integration suite exited with code {result.returncode}", file=sys.stderr, flush=True)
            return result.returncode
        print("[PASS] All MySQL + RabbitMQ integration tests passed", flush=True)
        return 0
    finally:
        print(f"[CLEANUP] Removing disposable containers: {', '.join(containers)}", flush=True)
        verify_cleanup(containers)
        print("[CLEANUP] Verified zero leftover containers", flush=True)


if __name__ == "__main__":
    raise SystemExit(main())
