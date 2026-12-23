"""Obtain/renew a public IP certificate and atomically publish it to Traefik."""
import hashlib
import ipaddress
import os
from pathlib import Path
import subprocess
import time

STATE = Path("/etc/letsencrypt")
CERTS = Path("/certs")
DYNAMIC = Path("/dynamic")


def atomic_write(path, data, mode=0o600):
    tmp = path.with_name("." + path.name + ".tmp")
    with tmp.open("wb") as output:
        os.chmod(tmp, mode)
        output.write(data)
    tmp.replace(path)


def publish(lineage, certs=CERTS, dynamic=DYNAMIC):
    chain = (lineage / "fullchain.pem").read_bytes()
    key = (lineage / "privkey.pem").read_bytes()
    version = hashlib.sha256(chain).hexdigest()
    cert_name = version + ".crt"
    key_name = version + ".key"
    atomic_write(certs / cert_name, chain)
    atomic_write(certs / key_name, key)
    config = f"""tls:
  stores:
    default:
      defaultCertificate:
        certFile: /certs/{cert_name}
        keyFile: /certs/{key_name}
""".encode()
    target = dynamic / "certificate.yaml"
    if not target.exists() or target.read_bytes() != config:
        atomic_write(target, config)
        print("Published certificate to Traefik", flush=True)


def main():
    ip = ipaddress.IPv4Address(os.environ["API_IP"])
    if not ip.is_global:
        raise ValueError("API_IP must be a globally routable IPv4 address")
    email = os.environ["ACME_EMAIL"].strip()
    if not email:
        raise ValueError("ACME_EMAIL must be set")
    staging = os.environ.get("ACME_STAGING", "false").lower()
    if staging not in ("true", "false"):
        raise ValueError("ACME_STAGING must be true or false")
    name = f"cardhub-{ip}" + ("-staging" if staging == "true" else "")
    lineage = STATE / "live" / name
    certonly = [
        "certbot", "certonly", "--standalone", "--http-01-port", "8080",
        "--preferred-profile", "shortlived", "--ip-address", str(ip),
        "--cert-name", name, "--email", email, "--agree-tos", "--non-interactive",
        "--keep-until-expiring",
    ]
    if staging == "true":
        certonly.append("--staging")

    # Give Traefik time to start and load its HTTP challenge router.
    time.sleep(10)
    while True:
        try:
            if lineage.exists():
                publish(lineage)
                subprocess.run(
                    ["certbot", "renew", "--cert-name", name, "--non-interactive"],
                    check=True,
                )
            else:
                subprocess.run(certonly, check=True)
            publish(lineage)
        except (OSError, subprocess.CalledProcessError) as error:
            print(f"Certificate operation failed: {error}", flush=True)
            # Retry bootstrap/renewal failures sooner, without a tight ACME loop.
            time.sleep(15 * 60)
            continue
        # Check twice as often as the conventional twice-daily renewal schedule.
        time.sleep(6 * 60 * 60)


if __name__ == "__main__":
    main()
