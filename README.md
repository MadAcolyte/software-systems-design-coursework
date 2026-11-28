# Phishing simulation system with AI

A single-company SaaS system that tests employees' phishing awareness: it sends
training phishing e-mails and uses an AI that impersonates the sender to continue
the conversation with suspicious recipients. Java 21, Spring Boot backend, JavaFX
desktop client, MySQL.

```text
pom.xml                     Maven aggregator (packaging: pom)
mvnw / mvnw.cmd / .mvn/      Shared Maven wrapper
compose.yaml                Docker Compose: MySQL + backend
backend/
  Dockerfile                Backend container image
  .env.example              Template for backend/.env (secrets, DB, Gmail, Gemini)
  src/main/java/com/dev/backend/BackendApplication.java
desktop/
  src/main/java/            JavaFX application, launcher and controllers
  src/main/resources/view/  FXML views (app, campaign, configuration, templates, training, users)
ARCHITECTURE.md             Architecture document (components, data path, AI, changes since stage I)
```

## Run the backend in Docker (one command)

The backend and its MySQL database start together in containers. This is the
recommended way to run the system.

1. Create `backend/.env` by copying `backend/.env.example`, then fill in the
   Gmail and Gemini values (each key is described in
   [backend/.env.example](backend/.env.example)). The Docker
   database account defaults to `phishing`/`phishing`; nothing else is required
   for the database.
2. From the repository root, run:

   ```powershell
   docker compose --env-file backend/.env up --build
   ```

That one command builds the backend image, starts MySQL, waits until it is
healthy, then starts the backend on `http://localhost:8080`. All configuration
comes from environment variables; nothing is baked into the image. MySQL data
persists in the `mysql-data` volume.

Stop it with Ctrl+C, or from another terminal:

```powershell
docker compose --env-file backend/.env down
```

## Run the desktop client

The JavaFX client is a graphical Windows application, so it runs on the host (not
in a container) and connects to the backend at `http://localhost:8080`. With the
backend running (Docker or locally), start it from the repository root:

```powershell
.\mvnw.cmd -pl desktop javafx:run
```

It opens a login form, authenticates through the backend, then shows the
signed-in user's screens by role. To point it at a different backend, pass
`-Dphishing.api.url=http://host:8080`.

## Prerequisites

- **For Docker:** Docker Desktop (Compose v2). Internet access on the first
  build to download the base images and Maven dependencies.
- **For the desktop client and local builds:** JDK 21 with `JAVA_HOME` set, and a
  graphical Windows session for JavaFX.
- Tests use an in-memory H2 database, so no database server is needed to build
  and verify.

## Build and verify

Build both modules and run every test (no database server needed):

```powershell
.\mvnw.cmd clean verify
```

## Run the backend without Docker

For local development against your own MySQL, put the database credentials in
`backend/.env` (`DB_USERNAME`, `DB_PASSWORD`; these may be `root`) and run:

```powershell
.\mvnw.cmd -pl backend spring-boot:run
```

For a disposable smoke test using only the in-memory test database:

```powershell
.\mvnw.cmd -pl backend spring-boot:run "-Dspring-boot.run.useTestClasspath=true" "-Dspring-boot.run.profiles=test"
```

The backend listens on port 8080. Normal startup also requires the Gmail settings
described in [backend/.env.example](backend/.env.example).

## Architecture document and stage III checks

The architecture document is [ARCHITECTURE.md](ARCHITECTURE.md): the final
component diagram, the data path for one user action, the design decision in
code, the AI role and how its replies are checked, and what changed since stage I.

Repeatable stage III verifications (run from the repository root, Java 21):

```powershell
.\mvnw.cmd -pl backend test "-Dtest=AccessControlMatrixTest,TenantIsolationTest"
```

Security quality attribute: every role tries every protected endpoint
(`AccessControlMatrixTest`, 225 attempts) and one organisation's user cannot
reach another's data (`TenantIsolationTest`).

```powershell
.\mvnw.cmd -pl backend test "-Dtest=ReliabilityTest,ReplyQualityEvaluationTest,StatelessSessionTest"
```

Reliability: a reply and the simulation state survive an AI or Gmail outage
(`ReliabilityTest`). AI reply quality: a labelled benchmark of example replies,
with the actual result written to `backend/target/ai-quality-report.txt`
(`ReplyQualityEvaluationTest`). Stateless API: a token issued by one backend
instance is accepted by a fresh one (`StatelessSessionTest`).

## Application notes

The Spring Boot backend groups authentication, users, templates, campaigns,
Gmail integration, the AI persuasion loop and training under `com.dev.backend`.
Engineers administer users and templates within their organization; managers plan
campaigns and review results; analysts run simulations and assign training;
employees take part in their mailbox and view their own results and training.

Every request is authorized on the server by role (`@PreAuthorize`), and the
organization is always taken from the signed-in user, never from the request, so
one client's data is never reachable by another. Sessions and pending Gmail
authorizations are stored in the database, so the API keeps no per-request state
in process memory.
