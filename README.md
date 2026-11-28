# Phishing

Java 21 project with two independent Maven modules. Open the root `pom.xml`
in IntelliJ IDEA and reload Maven to import both modules. Set the project SDK
and Maven runner JDK to Java 21.

```text
pom.xml                     Maven aggregator (packaging: pom)
mvnw / mvnw.cmd / .mvn/      Shared Maven wrapper
backend/
  pom.xml                   Spring Boot dependencies and plugin
  src/main/java/com/dev/backend/BackendApplication.java
  src/main/resources/       Backend configuration
  src/test/                 Context test and isolated H2 test configuration
desktop/
  pom.xml                   JavaFX dependencies and launch plugin
  src/main/java/            Java module, application, launcher and controller
  src/main/resources/       FXML view
```

## Prerequisites

- JDK 21 with `JAVA_HOME` pointing to the JDK.
- Internet access on the first build to download Maven and dependencies.
- A graphical Windows session for JavaFX.
- An accessible MySQL database for normal backend runs. Tests use an in-memory
  H2 database in the `test` profile; no database server is needed for verification.

## Windows commands

Run all commands in PowerShell from the repository root.

Build and verify both modules:

```powershell
.\mvnw.cmd clean verify
```

Start the backend (replace values with your local database settings):

```powershell
$env:SPRING_DATASOURCE_URL = 'jdbc:mysql://localhost:3306/phishing'
$env:SPRING_DATASOURCE_USERNAME = 'phishing'
$env:SPRING_DATASOURCE_PASSWORD = '<your-local-password>'
.\mvnw.cmd -pl backend spring-boot:run
```

Start the desktop app independently in another terminal:

```powershell
.\mvnw.cmd -pl desktop javafx:run
```

For a disposable backend smoke test using only the test database:

```powershell
.\mvnw.cmd -pl backend spring-boot:run "-Dspring-boot.run.useTestClasspath=true" "-Dspring-boot.run.profiles=test"
```

Stop either application with Ctrl+C (or close the desktop window).
The backend listens on port 8080 by default. Normal startup also requires the Gmail settings described in [backend/GMAIL.md](backend/GMAIL.md).

## Containerised run (Docker)

The backend and its MySQL database start together with one command. Fill in
`backend/.env` first (copy from `backend/.env.example`); every setting is read
from environment variables, nothing is baked into the image. From the repository
root:

```powershell
docker compose --env-file backend/.env up --build
```

MySQL data persists in the `mysql-data` volume; the backend is published on
`http://localhost:8080`. Stop it with Ctrl+C, or `docker compose down`.

## Architecture document and III stage checks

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

## Application

The desktop opens a login form, authenticates through the backend, then loads the signed-in user's profile. Managers can open Assignments and Results. Assignments supports filtering and editing drafts. Completed campaigns remain available as evidence. Results shows the selected campaign with its outcome and delivery statistics and one row per employee, loaded from `GET /campaigns/{id}/summary` (managers only).

The Spring Boot backend groups authentication, users, templates, campaigns and Gmail integration under `com.dev.backend`. Engineers administer users and templates within their organization. The manager directory at `GET /users/directory` returns the fields the editor needs. `GET /auth/me` returns the signed-in user's own profile.

Active desktop layouts live in `desktop/src/main/resources/mvp`.

A legacy campaign containing references to another organization causes the affected list or detail request to return HTTP 409. A manager who knows the draft ID can repair it by submitting its complete, organization-local configuration to PUT /campaigns/{id}. Existing targets remain stored until that explicit update. Completed records stay read-only.
