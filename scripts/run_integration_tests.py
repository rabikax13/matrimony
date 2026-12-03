"""Run browser or private API tests with disposable local services."""

import argparse
import base64
import os
from pathlib import Path
import secrets
import shutil
import socket
import subprocess
from tempfile import TemporaryDirectory
import time
import urllib.request
import uuid


ROOT = Path(__file__).resolve().parents[1]
BACKEND = ROOT / "matrimony-backend"
HOST = "127.0.0.1"


def binary(setting, name, fallback=None):
    configured = os.environ.get(setting) or shutil.which(name) or fallback
    if not configured or not os.access(configured, os.X_OK):
        raise RuntimeError(f"Set {setting} to the path to the {name} executable.")
    return str(configured)


def ports(count):
    listeners = [socket.socket() for _ in range(count)]
    try:
        for listener in listeners:
            listener.bind((HOST, 0))
        return [listener.getsockname()[1] for listener in listeners]
    finally:
        for listener in listeners:
            listener.close()


def ready(process, url=None, pg_check=None):
    deadline = time.monotonic() + 20
    while time.monotonic() < deadline and process.poll() is None:
        try:
            if url:
                with urllib.request.urlopen(url, timeout=0.5) as response:
                    if response.status == 200:
                        return
            elif subprocess.run(pg_check, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL).returncode == 0:
                return
        except OSError:
            pass
        time.sleep(0.15)
    raise RuntimeError(f"{process.args[0]} did not become ready.")


def start_services(directory, processes, browser):
    pg_dir = os.environ.get("MATRIMONY_E2E_PG_BIN") or str(Path(
        binary("MATRIMONY_E2E_INITDB", "initdb", "/opt/homebrew/opt/postgresql@17/bin/initdb")
    ).parent)
    pg = Path(pg_dir)
    db_port, smtp_port, ui_port, mail_port, s3_port, console_port = ports(6)
    db_name = "matrimony_browser_test" if browser else "matrimony_private_access_test"

    def start(name, command, **kwargs):
        with (directory / (name + ".log")).open("w") as log:
            process = subprocess.Popen(command, stdout=log, stderr=subprocess.STDOUT, **kwargs)
        processes.append(process)
        return process

    subprocess.run([pg / "initdb", "-D", directory / "pgdata", "-U", "postgres",
                    "-A", "trust", "--no-locale"], check=True, stdout=subprocess.DEVNULL)
    db = start("postgres", [pg / "postgres", "-D", directory / "pgdata",
                           "-h", HOST, "-p", str(db_port), "-k", directory])
    ready(db, pg_check=[pg / "pg_isready", "-h", HOST, "-p", str(db_port), "-t", "1"])
    subprocess.run([pg / "createdb", "-h", HOST, "-p", str(db_port), "-U", "postgres",
                    db_name], check=True, env={**os.environ, "PGCONNECT_TIMEOUT": "5"})

    # Use the app defaults while excluding this checkout's optional local secrets import.
    defaults = BACKEND / "src/main/resources/application.properties"
    properties = directory / "e2e.properties"
    properties.write_text("\n".join(line for line in defaults.read_text().splitlines()
                                    if not line.startswith("spring.config.import=")) + "\n")
    env = {
        **os.environ,
        "SPRING_CONFIG_LOCATION": f"classpath:/application.yaml,file:{properties}",
        "SPRING_DATASOURCE_URL": f"jdbc:postgresql://{HOST}:{db_port}/{db_name}",
        "SPRING_DATASOURCE_USERNAME": "postgres",
        "SPRING_DATASOURCE_PASSWORD": "test",
        "EMAIL_ENCRYPTION_KEY": base64.b64encode(secrets.token_bytes(32)).decode(),
        "EMAIL_HMAC_KEY": base64.b64encode(secrets.token_bytes(32)).decode(),
        "MATRIMONY_ACCESS_LOG_DIR": str(directory / "access"),
        "SMTP_HOST": HOST,
        "SMTP_PORT": str(smtp_port),
        "SESSION_COOKIE_SECURE": "false",
        "SEARCH_RATE_LIMIT_PER_MINUTE": "30",
        "PROFILE_VIEW_RATE_LIMIT_PER_MINUTE": "60",
    }
    if not browser:
        return env

    mailpit = binary("MATRIMONY_E2E_MAILPIT", "mailpit", "/opt/homebrew/opt/mailpit/bin/mailpit")
    minio = binary("MATRIMONY_E2E_MINIO", "minio", str(
        Path.home() / "Documents/ChatGPT/matrimony/.local-photo-storage/minio"
    ))
    storage_key = "test-matrimony"
    storage_secret = secrets.token_hex(16)
    mail_url = f"http://{HOST}:{mail_port}"
    mail = start("mailpit", [mailpit, "--listen", f"{HOST}:{mail_port}",
                            "--smtp", f"{HOST}:{smtp_port}", "--database", directory / "mail.db",
                            "--disable-version-check"])
    ready(mail, url=mail_url + "/api/v1/messages?limit=1")
    s3_url = f"http://{HOST}:{s3_port}"
    storage = start("minio", [minio, "server", directory / "objects",
                              "--address", f"{HOST}:{s3_port}", "--console-address", f"{HOST}:{console_port}"],
                    env={**os.environ, "MINIO_ROOT_USER": storage_key, "MINIO_ROOT_PASSWORD": storage_secret})
    ready(storage, url=s3_url + "/minio/health/live")

    account = str(uuid.uuid4())
    admin_secret = base64.b32encode(secrets.token_bytes(20)).decode()
    frontend = f"http://{HOST}:{ui_port}"
    return {
        **env,
        "MATRIMONY_E2E_ENABLED": "true",
        "MATRIMONY_E2E_ADMIN_ID": account,
        "MATRIMONY_E2E_ADMIN_SECRET": admin_secret,
        "MATRIMONY_E2E_MAIL_URL": mail_url,
        "MATRIMONY_E2E_UI_PORT": str(ui_port),
        "ADMIN_TOTP_SECRETS": f"{account}={admin_secret}",
        "MATRIMONY_FRONTEND_URL": frontend,
        "PHOTO_S3_ENDPOINT": s3_url,
        "PHOTO_S3_BUCKET": "matrimony-browser-test",
        "PHOTO_S3_ACCESS_KEY": storage_key,
        "PHOTO_S3_SECRET_KEY": storage_secret,
    }


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("suite", choices=("browser", "access"))
    browser = parser.parse_args().suite == "browser"
    test = "BrowserJourneyTest" if browser else "PrivateApiAccessIntegrationTest"
    with TemporaryDirectory(prefix="matrimony-test-", dir="/tmp") as tmp:
        directory = Path(tmp)
        processes = []
        try:
            env = start_services(directory, processes, browser)
            return subprocess.run([BACKEND / "mvnw", f"-Dtest={test}", "test"],
                                  cwd=BACKEND, env=env, check=False).returncode
        except (OSError, RuntimeError, subprocess.CalledProcessError) as failure:
            print(f"Could not run the integration tests. {failure}", flush=True)
            return 1
        finally:
            for process in reversed(processes):
                if process.poll() is not None:
                    continue
                process.terminate()
                try:
                    process.wait(timeout=5)
                except subprocess.TimeoutExpired:
                    process.kill()
                    process.wait(timeout=5)


if __name__ == "__main__":
    raise SystemExit(main())
