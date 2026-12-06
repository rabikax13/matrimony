# Together Matrimony

React and TypeScript frontend, Spring Boot API, and PostgreSQL. Flyway manages the database schema. In local development, Docker runs PostgreSQL and the frontend and backend run on the host.

## Start locally

Use Docker with Compose, JDK 25 or 26, and Node.js 22. Maven targets Java 25. Start from the project root.

1. If you do not already have a local `.env`, copy the template.

   ```sh
   cp .env.example .env
   ```

   Replace the sample passwords and keys. Run `openssl rand -hex 24` separately for each password and `openssl rand -base64 32` separately for the two email keys and the JWT key. Keep the email encryption and HMAC keys when restoring an existing database. Keep `.env` private.

2. Start PostgreSQL.

   ```sh
   docker compose up -d --wait db
   docker compose ps db
   ```

   PostgreSQL listens on `127.0.0.1:5432` with database `matrimony`, user `postgres`, and the `DB_PASSWORD` from `.env`. Flyway applies migrations when Spring Boot starts. Hibernate validates the result. The `matrimony-local` Compose project has its own named volume. The database stays on disk when you run `docker compose stop db`.

3. Start any local services needed for your test. Mailpit receives signup and sign-in codes. MinIO handles photo uploads and previews.

   **Mailpit.** With Mailpit installed, run this in a terminal and leave it running.

   ```sh
   mkdir -p .local-data
   mailpit --listen 127.0.0.1:8025 --smtp 127.0.0.1:1025 --database .local-data/mailpit.db --disable-version-check
   ```

   Open [the local inbox](http://127.0.0.1:8025/). It keeps messages in `.local-data/mailpit.db` across restarts. Configure a real email sender for public deployments.

   **MinIO.** With `minio` and `mc` installed, start storage in a separate terminal.

   ```sh
   set -a
   . ./.env
   set +a
   mkdir -p .local-data/minio
   MINIO_ROOT_USER="$PHOTO_S3_ACCESS_KEY" MINIO_ROOT_PASSWORD="$PHOTO_S3_SECRET_KEY" \
     minio server .local-data/minio --address 127.0.0.1:9000 --console-address 127.0.0.1:9001
   ```

   Create the private bucket once from another terminal at the project root.

   ```sh
   set -a
   . ./.env
   set +a
   mc --config-dir .local-data/mc alias set matrimony-local "$PHOTO_S3_ENDPOINT" "$PHOTO_S3_ACCESS_KEY" "$PHOTO_S3_SECRET_KEY"
   mc --config-dir .local-data/mc mb --ignore-existing "matrimony-local/$PHOTO_S3_BUCKET"
   ```

4. Run Spring Boot. In IntelliJ, open the backend Maven project, select JDK 25 or 26, and use the values from `.env` as environment variables for `MatrimonyBackendApplication`. If you have an existing run configuration, check `SPRING_DATASOURCE_URL` and `SPRING_DATASOURCE_USERNAME` there. They should match this database.

   The terminal alternative loads `.env` and then runs the Maven wrapper.

   ```sh
   set -a
   . ./.env
   set +a
   cd matrimony-backend
   ./mvnw spring-boot:run
   ```

5. Start the frontend in another terminal at the project root.

   ```sh
   cd frontend
   npm ci
   npm run dev
   ```

   Open [Together Matrimony](http://127.0.0.1:5173/). Vite forwards API and chat socket requests to the backend on port 8080. For API testing, open [Swagger UI](http://127.0.0.1:8080/api/docs) after starting the backend with `MATRIMONY_API_DOCS_ENABLED=true`.

## Local addresses

| Service | Address |
|---|---|
| React | [127.0.0.1:5173](http://127.0.0.1:5173/) |
| Spring Boot | [127.0.0.1:8080](http://127.0.0.1:8080/api/auth/csrf) |
| PostgreSQL | `127.0.0.1:5432` |
| Mailpit | [127.0.0.1:8025](http://127.0.0.1:8025/) for the inbox, `127.0.0.1:1025` for SMTP |
| MinIO | `127.0.0.1:9000` for storage, [127.0.0.1:9001](http://127.0.0.1:9001/) for the console |

If port 5432 is already occupied, check what is listening with `lsof -nP -iTCP:5432 -sTCP:LISTEN`. The new Compose database uses a separate volume from earlier stacks. To carry data over, restore a PostgreSQL backup using the corresponding existing encryption keys.

## Request flow

1. **Request** — React sends a request to Spring Boot.
2. **Security filter** — Spring Security checks the JWT and the route's access rules.
3. **Controller** — the endpoint reads and validates the request DTO.
4. **Service** — the business rules run and check the signed-in account's access.
5. **Repository** — Spring Data JPA reads or writes the data.
6. **Database** — PostgreSQL stores the result. Flyway owns the schema.

## Run checks

```sh
python3 scripts/run_integration_tests.py backend
cd frontend
npm run lint
npm run build
npm run test:e2e
```

The integration runner starts its own temporary services. See the [API guide](api.md) for endpoints and the [trust and privacy guide](security/trust-phase.md) for signup, export, and provider checks.
