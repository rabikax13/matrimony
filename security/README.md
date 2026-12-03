# Security checks

## ZAP passive scan

1. Install [ZAP](https://www.zaproxy.org/download/) with its Automation Framework,
   Passive Scanner, and Report Generation add-ons. The runner also needs Python 3,
   the project's Java version, Node.js, and PostgreSQL command-line tools.
2. Run `npm --prefix frontend ci` from the repository root.
3. Run the scan from the repository root. Set the path to your ZAP launcher, or
   omit `MATRIMONY_ZAP` if `zap.sh` is on your PATH.

   ```sh
   MATRIMONY_ZAP=/absolute/path/to/zap.sh python3 -B scripts/run_zap_passive.py
   ```

   If ZAP needs a different JDK from the application, set
   `MATRIMONY_ZAP_JAVA_HOME`. To select the PostgreSQL tools, set
   `MATRIMONY_E2E_PG_BIN` to their bin directory.
4. Open `reports/security/zap-report.html` in your browser. Expand the alert
   names to see the affected routes. The JSON version is next to it. The
   command returns a failing status if ZAP fails or reports a medium or high
   alert. Read the terminal for scan errors and the report for findings from a
   completed scan.

The script runs a built frontend and a Spring Boot instance with an empty,
temporary PostgreSQL database. The plan reads public screens and checks
anonymous API responses through the frontend proxy. It uses GET requests and
passive rules. The browser and private API suites in [api.md](../api.md)
exercise signed-in behavior. Review deployment HTTPS and cookie settings in
the deployed environment as well. To verify React and live chat on the built
frontend, run `MATRIMONY_E2E_PREVIEW=1 npm --prefix frontend run test:e2e`.

## Dependabot

1. Merge `.github/dependabot.yml` into the repository's default branch.
2. In GitHub, open the repository settings and look for **Dependabot** in the
   security settings. Enable **Dependabot alerts** and **Dependabot security
   updates**. GitHub displays these controls to repository administrators.
3. Open **Security → Dependabot alerts** for advisory details and **Pull
   requests** for proposed upgrades. npm and Maven version updates run weekly.
4. For each advisory, check the affected version, review the upgrade, and rerun
   the relevant tests before merging. To check the installed frontend
   dependencies immediately, run `npm --prefix frontend audit`. With
   [OSV-Scanner](https://google.github.io/osv-scanner/installation/) installed,
   check backend dependencies with
   `osv-scanner scan source --lockfile=matrimony-backend/pom.xml`.

[GitHub documentation on Dependabot security updates](https://docs.github.com/en/code-security/how-tos/secure-your-supply-chain/secure-your-dependencies/configure-security-updates)
