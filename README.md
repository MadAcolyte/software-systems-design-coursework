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

## Application

The desktop opens a login form, authenticates through the backend, then loads the signed-in user's profile. Managers can open Assignments and Results. Assignments supports filtering and editing drafts. Completed campaigns remain available as evidence. Results displays the selected campaign and its participants alongside the visible statistics prototypes.

The Spring Boot backend groups authentication, users, templates, campaigns and Gmail integration under `com.dev.backend`. Engineers administer users and templates within their organization. The manager directory at `GET /users/directory` returns the fields the editor needs. `GET /auth/me` returns the signed-in user's own profile.

Active desktop layouts live in `desktop/src/main/resources/mvp`. The older `shell.fxml` and `assignedSimulations-view.fxml` files are prototypes outside the current navigation.

A legacy campaign containing references to another organization causes the affected list or detail request to return HTTP 409. A manager who knows the draft ID can repair it by submitting its complete, organization-local configuration to PUT /campaigns/{id}. Existing targets remain stored until that explicit update. Completed records stay read-only.
