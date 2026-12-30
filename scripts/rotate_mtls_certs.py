#!/usr/bin/env python3
"""
ALOP Cloud V7.0 Zero-Downtime mTLS Certificate Rotation & K8s Secret Drill.

Proves 3-phase Dual-CA overlap rotation using real PKCS12 stores and real JDK 21 TLS 1.3
mutual authentication handshakes (no mocks):
  Phase 1 (Baseline):     Gen-1 CA + Gen-1 server/client -> Gen-1 <-> Gen-1 PASS
  Phase 2 (Dual-CA):      Truststore holds BOTH Gen-1 CA & Gen-2 CA ->
                          Gen-1 client <-> Gen-2 server PASS, Gen-2 client <-> Gen-1 server PASS,
                          Gen-2 client <-> Gen-2 server PASS (zero-downtime rolling window)
  Phase 3 (Decommission): Truststore holds Gen-2 CA ONLY ->
                          Gen-2 client <-> Gen-2 server PASS, Gen-1 client <-> Gen-2 server REJECTED

Optional --k8s-drill: creates a disposable Kubernetes namespace, executes live Secret
creation -> Gen-1 -> Dual-CA -> Gen-2 patch rotations on 'alop-mtls-certs', verifies
Secret keys/metadata via kubectl, and deletes the disposable namespace in finally.

Usage:
  python scripts/rotate_mtls_certs.py
  python scripts/rotate_mtls_certs.py --k8s-drill
"""

from __future__ import annotations

import argparse
import os
import secrets
import shutil
import subprocess
import sys
import tempfile
from pathlib import Path

SAN_EXT = (
    "SAN=DNS:alop-iam,DNS:alop-tenant,DNS:alop-gateway,"
    "DNS:alop-iam.alop-cloud.svc.cluster.local,DNS:alop-tenant.alop-cloud.svc.cluster.local,"
    "DNS:localhost,IP:127.0.0.1"
)

JAVA_PROBE_SRC = r"""
import java.io.FileInputStream;
import java.net.InetAddress;
import java.security.KeyStore;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicReference;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLServerSocket;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.TrustManagerFactory;

public class MtlsHandshakeProbe {
  public static void main(String[] args) throws Exception {
    if (args.length != 5) {
      System.err.println("Usage: <serverKs> <serverTs> <clientKs> <clientTs> <password>");
      System.exit(2);
    }
    char[] pwd = args[4].toCharArray();
    SSLContext srvCtx = buildCtx(args[0], args[1], pwd);
    SSLContext cliCtx = buildCtx(args[2], args[3], pwd);

    try (SSLServerSocket server = (SSLServerSocket) srvCtx.getServerSocketFactory()
        .createServerSocket(0, 5, InetAddress.getByName("127.0.0.1"))) {
      server.setNeedClientAuth(true);
      server.setSoTimeout(5000);
      int port = server.getLocalPort();
      AtomicReference<Throwable> srvErr = new AtomicReference<>();
      CountDownLatch done = new CountDownLatch(1);
      Thread t = new Thread(() -> {
        try (SSLSocket s = (SSLSocket) server.accept()) {
          s.setSoTimeout(5000);
          s.startHandshake();
          s.getOutputStream().write("OK".getBytes());
          s.getOutputStream().flush();
        } catch (Throwable ex) {
          srvErr.set(ex);
        } finally {
          done.countDown();
        }
      });
      t.start();

      try (SSLSocket client = (SSLSocket) cliCtx.getSocketFactory().createSocket("127.0.0.1", port)) {
        client.setSoTimeout(5000);
        client.startHandshake();
        byte[] buf = new byte[2];
        int n = client.getInputStream().read(buf);
        if (n != 2 || !"OK".equals(new String(buf))) {
          throw new IllegalStateException("Unexpected payload");
        }
      }
      done.await();
      if (srvErr.get() != null) {
        throw new RuntimeException(srvErr.get());
      }
      System.out.println("HANDSHAKE_OK");
    }
  }

  private static SSLContext buildCtx(String ksPath, String tsPath, char[] pwd) throws Exception {
    KeyStore ks = KeyStore.getInstance("PKCS12");
    try (FileInputStream in = new FileInputStream(ksPath)) { ks.load(in, pwd); }
    KeyManagerFactory kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
    kmf.init(ks, pwd);

    KeyStore ts = KeyStore.getInstance("PKCS12");
    try (FileInputStream in = new FileInputStream(tsPath)) { ts.load(in, pwd); }
    TrustManagerFactory tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
    tmf.init(ts);

    SSLContext ctx = SSLContext.getInstance("TLSv1.3");
    ctx.init(kmf.getKeyManagers(), tmf.getTrustManagers(), null);
    return ctx;
  }
}
"""


def run(cmd: list[str], *, check: bool = True) -> subprocess.CompletedProcess[str]:
    return subprocess.run(cmd, capture_output=True, text=True, check=check)


def generate_generation(work: Path, gen: str, pwd: str) -> dict[str, Path]:
    ca_ks = work / f"ca-{gen}.p12"
    ca_crt = work / f"ca-{gen}.crt"
    srv_ks = work / f"iam-server-{gen}.p12"
    cli_ks = work / f"client-{gen}.p12"
    ts_ks = work / f"truststore-{gen}.p12"

    # 1. CA keypair & self-signed cert
    run([
        "keytool", "-genkeypair", "-alias", f"alop-ca-{gen}", "-keyalg", "RSA", "-keysize", "2048",
        "-validity", "365", "-dname", f"CN=alop-prod-ca-{gen},O=ALOP",
        "-ext", "bc:c=ca:true,pathlen:1", "-ext", "ku:c=keyCertSign,cRLSign",
        "-keystore", str(ca_ks), "-storetype", "PKCS12", "-storepass", pwd, "-keypass", pwd,
    ])
    run([
        "keytool", "-exportcert", "-alias", f"alop-ca-{gen}", "-keystore", str(ca_ks),
        "-storepass", pwd, "-rfc", "-file", str(ca_crt),
    ])

    # 2. Signed leaf stores (iam-server & mtls client)
    for role, ks_path, cn in [
        ("iam-server", srv_ks, "alop-iam"),
        ("client", cli_ks, "alop-mtls-client"),
    ]:
        csr = work / f"{role}-{gen}.csr"
        crt = work / f"{role}-{gen}.crt"
        run([
            "keytool", "-genkeypair", "-alias", role, "-keyalg", "RSA", "-keysize", "2048",
            "-validity", "90", "-dname", f"CN={cn}-{gen},O=ALOP",
            "-keystore", str(ks_path), "-storetype", "PKCS12", "-storepass", pwd, "-keypass", pwd,
        ])
        run([
            "keytool", "-certreq", "-alias", role, "-keystore", str(ks_path),
            "-storepass", pwd, "-file", str(csr),
        ])
        run([
            "keytool", "-gencert", "-infile", str(csr), "-outfile", str(crt), "-rfc",
            "-keystore", str(ca_ks), "-storepass", pwd, "-alias", f"alop-ca-{gen}",
            "-validity", "90", "-ext", SAN_EXT,
        ])
        run([
            "keytool", "-importcert", "-noprompt", "-alias", f"alop-ca-{gen}",
            "-file", str(ca_crt), "-keystore", str(ks_path), "-storepass", pwd,
        ])
        run([
            "keytool", "-importcert", "-noprompt", "-alias", role,
            "-file", str(crt), "-keystore", str(ks_path), "-storepass", pwd,
        ])

    # 3. Generation-specific single-CA truststore
    run([
        "keytool", "-importcert", "-noprompt", "-alias", f"alop-ca-{gen}",
        "-file", str(ca_crt), "-keystore", str(ts_ks), "-storetype", "PKCS12", "-storepass", pwd,
    ])
    return {"ca_crt": ca_crt, "server": srv_ks, "client": cli_ks, "truststore": ts_ks}


def probe_tls(work: Path, srv_ks: Path, srv_ts: Path, cli_ks: Path, cli_ts: Path, pwd: str) -> bool:
    res = run([
        "java", "-cp", str(work), "MtlsHandshakeProbe",
        str(srv_ks), str(srv_ts), str(cli_ks), str(cli_ts), pwd,
    ], check=False)
    return res.returncode == 0 and "HANDSHAKE_OK" in res.stdout


def apply_k8s_secret(ns: str, iam_srv: Path, client: Path, truststore: Path, phase_label: str) -> None:
    dry = run([
        "kubectl", "create", "secret", "generic", "alop-mtls-certs",
        f"--namespace={ns}",
        f"--from-file=iam-server.p12={iam_srv}",
        f"--from-file=tenant-server.p12={iam_srv}",
        f"--from-file=client.p12={client}",
        f"--from-file=truststore.p12={truststore}",
        "--dry-run=client", "-o", "yaml",
    ])
    apply = subprocess.run(
        ["kubectl", "apply", "-f", "-"],
        input=dry.stdout,
        text=True,
        capture_output=True,
        check=True,
    )
    run([
        "kubectl", "annotate", "secret", "alop-mtls-certs",
        f"--namespace={ns}",
        f"alop.io/mtls-rotation-phase={phase_label}",
        "--overwrite",
    ])
    out = run(["kubectl", "get", "secret", "alop-mtls-certs", f"--namespace={ns}", "-o", "jsonpath={.metadata.annotations['alop\\.io/mtls-rotation-phase']}:{.data}"])
    assert phase_label in out.stdout and "truststore.p12" in out.stdout, f"K8s secret verify failed: {out.stdout}"
    print(f"[PASS] K8s Secret alop-mtls-certs applied & verified ({phase_label}): {apply.stdout.strip()}")


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--k8s-drill", action="store_true", help="Also execute live K8s Secret rotation in a disposable namespace")
    parser.add_argument("--k8s-namespace", default="alop-mtls-drill")
    args = parser.parse_args()

    pwd = secrets.token_hex(16)
    with tempfile.TemporaryDirectory(prefix="alop-mtls-drill-") as td:
        work = Path(td)
        java_src = work / "MtlsHandshakeProbe.java"
        java_src.write_text(JAVA_PROBE_SRC, encoding="utf-8")
        run(["javac", str(java_src)])

        g1 = generate_generation(work, "gen1", pwd)
        g2 = generate_generation(work, "gen2", pwd)

        # Dual-CA truststore containing BOTH Gen-1 and Gen-2 CAs
        dual_ts = work / "truststore-dual.p12"
        shutil.copyfile(g1["truststore"], dual_ts)
        run([
            "keytool", "-importcert", "-noprompt", "-alias", "alop-ca-gen2",
            "-file", str(g2["ca_crt"]), "-keystore", str(dual_ts), "-storetype", "PKCS12", "-storepass", pwd,
        ])

        # Phase 1: Baseline Gen-1 <-> Gen-1
        assert probe_tls(work, g1["server"], g1["truststore"], g1["client"], g1["truststore"], pwd), "Phase 1 failed"
        print("[PASS] Phase 1 (Baseline Gen-1): Gen-1 client <-> Gen-1 server TLS 1.3 mTLS handshake OK")

        # Phase 2: Dual-CA Transition (zero-downtime mixed fleet)
        ok_1to2 = probe_tls(work, g2["server"], dual_ts, g1["client"], dual_ts, pwd)
        ok_2to1 = probe_tls(work, g1["server"], dual_ts, g2["client"], dual_ts, pwd)
        ok_2to2 = probe_tls(work, g2["server"], dual_ts, g2["client"], dual_ts, pwd)
        assert ok_1to2 and ok_2to1 and ok_2to2, f"Phase 2 overlap failed: 1->2={ok_1to2}, 2->1={ok_2to1}, 2->2={ok_2to2}"
        print("[PASS] Phase 2 (Dual-CA Overlap): Gen-1->Gen-2 OK, Gen-2->Gen-1 OK, Gen-2->Gen-2 OK (zero-downtime rolling window)")

        # Phase 3: Decommission Gen-1 CA (Gen-2 only, Gen-1 rejected fail-closed)
        ok_new = probe_tls(work, g2["server"], g2["truststore"], g2["client"], g2["truststore"], pwd)
        rejected_old = not probe_tls(work, g2["server"], g2["truststore"], g1["client"], g2["truststore"], pwd)
        assert ok_new and rejected_old, f"Phase 3 failed: new={ok_new}, oldRejected={rejected_old}"
        print("[PASS] Phase 3 (Decommission Gen-1): Gen-2->Gen-2 OK, revoked Gen-1 client cleanly REJECTED (fail-closed)")

        if args.k8s_drill:
            ns = args.k8s_namespace
            run(["kubectl", "create", "namespace", ns], check=False)
            try:
                apply_k8s_secret(ns, g1["server"], g1["client"], g1["truststore"], "phase1-gen1")
                apply_k8s_secret(ns, g1["server"], g1["client"], dual_ts, "phase2a-dual-truststore")
                apply_k8s_secret(ns, g2["server"], g2["client"], dual_ts, "phase2b-gen2-certs-dual-ts")
                apply_k8s_secret(ns, g2["server"], g2["client"], g2["truststore"], "phase3-gen2-only")
            finally:
                run(["kubectl", "delete", "namespace", ns, "--wait=false"], check=False)
                print(f"[CLEANUP] Deleted disposable K8s drill namespace '{ns}'")

    print("\nMTLS_ROTATION_DRILL: ALL PHASES PASSED")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
