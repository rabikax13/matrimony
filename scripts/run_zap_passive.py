"""Scan the built Matrimony app on loopback using ZAP's passive rules."""

import json
import os
from pathlib import Path
import shutil
import subprocess
from tempfile import TemporaryDirectory

from run_integration_tests import BACKEND, HOST, ROOT, binary, ports, ready, start_services


FRONTEND = ROOT / "frontend"
REPORTS = ROOT / "reports" / "security"


def launch(command, directory, filename, processes, *, cwd, env):
    with (directory / filename).open("w") as log:
        process = subprocess.Popen(command, cwd=cwd, env=env, stdout=log, stderr=subprocess.STDOUT)
    processes.append(process)
    return process


def scan(directory, processes, zap):
    backend_port, frontend_port, zap_port = ports(3)
    backend = f"http://{HOST}:{backend_port}"
    frontend = f"http://{HOST}:{frontend_port}"
    app_env = {
        **start_services(directory, processes, browser=False),
        "SERVER_ADDRESS": HOST,
        "SERVER_PORT": str(backend_port),
        "MATRIMONY_FRONTEND_URL": frontend,
    }
    subprocess.run([BACKEND / "mvnw", "-B", "-DskipTests", "package"], cwd=BACKEND, check=True)
    subprocess.run(["npm", "run", "build"], cwd=FRONTEND, check=True)

    jar = BACKEND / "target" / "matrimony-backend-0.0.1-SNAPSHOT.jar"
    java = str(Path(app_env["JAVA_HOME"]) / "bin" / "java") if app_env.get("JAVA_HOME") else "java"
    api = launch([java, "-jar", jar], directory, "backend.log", processes, cwd=BACKEND, env=app_env)
    ready(api, url=backend + "/api/auth/csrf")
    web = launch(["node", "node_modules/vite/bin/vite.js", "preview", "--host", HOST,
                  "--port", str(frontend_port), "--strictPort"],
                 directory, "frontend.log", processes, cwd=FRONTEND,
                 env={**os.environ, "MATRIMONY_API_TARGET": backend})
    ready(web, url=frontend + "/api/auth/csrf")

    output = directory / "reports"
    output.mkdir()
    zap_env = {**os.environ, "MATRIMONY_ZAP_TARGET": frontend, "MATRIMONY_ZAP_REPORT_DIR": str(output)}
    if os.environ.get("MATRIMONY_ZAP_JAVA_HOME"):
        zap_env["JAVA_HOME"] = os.environ["MATRIMONY_ZAP_JAVA_HOME"]
    subprocess.run(
        [zap, "-cmd", "-silent", "-host", HOST, "-port", str(zap_port),
         "-dir", str(directory / "zap"), "-autorun", ROOT / "security" / "zap-passive.yaml"],
        cwd=ROOT, env=zap_env, check=True, timeout=300,
    )
    data = json.loads((output / "zap-report.json").read_text())
    alerts = [alert for site in data["site"] for alert in site["alerts"]]
    REPORTS.mkdir(parents=True, exist_ok=True)
    shutil.copytree(output / "zap-report", REPORTS / "zap-report", dirs_exist_ok=True)
    for name in ("zap-report.html", "zap-report.json"):
        shutil.copyfile(output / name, REPORTS / name)
    print(f"Open the ZAP report at {REPORTS / 'zap-report.html'}", flush=True)
    # ZAP risk codes 2 and 3 correspond to medium and high.
    return int(any(int(alert["riskcode"]) >= 2 for alert in alerts))


def main():
    with TemporaryDirectory(prefix="matrimony-zap-", dir="/tmp") as tmp:
        directory = Path(tmp)
        processes = []
        try:
            zap = binary("MATRIMONY_ZAP", "zap.sh")
            return scan(directory, processes, zap)
        except (OSError, RuntimeError, ValueError, subprocess.SubprocessError) as failure:
            print(f"Could not complete the ZAP scan. {failure}", flush=True)
            for name in ("backend.log", "frontend.log"):
                log = directory / name
                if log.is_file():
                    print("\n".join(log.read_text().splitlines()[-12:]), flush=True)
            return 1
        finally:
            for process in reversed(processes):
                if process.poll() is None:
                    process.terminate()
                    try:
                        process.wait(timeout=5)
                    except subprocess.TimeoutExpired:
                        process.kill()
                        process.wait(timeout=5)


if __name__ == "__main__":
    raise SystemExit(main())
