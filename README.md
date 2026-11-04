# Phishing Simulation System

A Java desktop application for running phishing-awareness simulations in multiple organizations. Managers prepare campaigns, assigned analysts control their execution, and the system records recipient activity and calculates outcomes.

## Technologies

| Technology | Purpose |
| --- | --- |
| Java 21 | Application language and runtime |
| Maven Wrapper | Multi-module builds and dependency management |
| Spring Boot 3.5.7 | Backend HTTP API and application configuration |
| JavaFX 21.0.6 / FXML | Desktop interface |
| Jakarta Persistence / Hibernate | Database access and entity mapping |
| Flyway | Versioned database migrations |
| MySQL 8.0.16+ or MariaDB 10.6+ | Persistent application data |
| JUnit 5 and H2 | Automated tests with an in-memory database |
| Gmail API / OAuth 2.0 | Real email sending and inbound processing |
| Gemini API | AI-generated replies and response review |
| Windows PowerShell 5.1+ | Local startup and configuration scripts |

## Purpose and application logic

The prototype implements a campaign workflow from setup to recorded results:

1. A manager selects a template, recipients, an analyst, and campaign dates.
2. The assigned analyst starts the campaign within its scheduled window.
3. The backend creates delivery work and processes simulation events.
4. The analyst can pause, resume, or complete the campaign.
5. Results and event history are available in the desktop application.

The first valid link click produces `FAILED`; the first valid report produces `SUCCESSFUL_DETECTION`. A confirmed sent simulation without a decisive event becomes `NO_RESPONSE` at expiry. Opens and replies are observations and do not determine the final outcome. Early administrative completion cancels unresolved simulations without assigning an employee outcome.

Business rules reject invalid transitions, empty campaigns, out-of-window starts, and unauthorized access. Transactions and locking protect concurrent operations and roll back failed changes.

AI output is validated before use, then reviewed separately. Invalid output and provider failures are recorded as failed attempts.

### Organization isolation

Demo organizations `a` and `b` have separate users and campaigns. The backend derives organization context from the authenticated session and checks ownership in queries and write operations. Isolation is enforced by application and persistence logic, not only by hiding records in the interface.

## Project structure

- `core/` — domain models, business rules, service logic, and repository/provider interfaces.
- `backend/` — HTTP API, persistence, migrations, scheduling, Gmail and Gemini adapters.
- `desktop/` — JavaFX interface and HTTP client.
- `tests/` — active automated tests.
- `archived-tests/` — additional tests available through a separate Maven profile.
- `config/` — configuration examples.
- `legacyFiles/` — preserved legacy sources, excluded from normal MVP startup.

## Run locally on Windows

### 1. Install prerequisites

Install JDK 21 and set `JAVA_HOME`. Install MySQL 8.0.16+ or MariaDB 10.6+ and start the database server. Use PowerShell 5.1 or newer.

The Maven Wrapper downloads Maven and dependencies on the first build, so internet access is required. A separate Maven installation is not needed.

### 2. Create a database

For local MySQL, execute the following as a database administrator. Replace the password placeholder:

```sql
CREATE DATABASE phishing_mvp CHARACTER SET utf8mb4 COLLATE utf8mb4_bin;
CREATE USER 'phishing_mvp'@'localhost' IDENTIFIED BY '<database-password>';
GRANT ALL PRIVILEGES ON phishing_mvp.* TO 'phishing_mvp'@'localhost';
```

Use a dedicated schema. For MariaDB, use the same schema/account setup and configure a JDBC URL such as `jdbc:mariadb://127.0.0.1:3307/phishing_mvp`; adjust the host and port to your server. MySQL uses `jdbc:mysql://127.0.0.1:3306/phishing_mvp`. The account host must match the client connection allowed by your database server.

### 3. Configure the application

From the repository root:

```powershell
New-Item -ItemType Directory -Force .mvp-local | Out-Null
Copy-Item config/mvp.mysql.example.psd1 .mvp-local/mvp.psd1
```

Copy the example only during initial setup; preserve an existing private configuration. For MariaDB, use `config/mvp.fake.example.psd1` instead.

Edit `.mvp-local/mvp.psd1`:

- Set `MVP_DB_URL`, `MVP_DB_USER`, and `MVP_DB_PASSWORD`.
- Set `MVP_DEMO_PASSWORD` for newly created demo accounts.
- Keep `MVP_PROVIDER_MODE = 'fake'` for the initial local demonstration.

Fake mode needs no Gmail or Gemini credentials. It uses simulated delivery receipts and does not send real email or poll inboxes.

### 4. Prepare demo data and launch

```powershell
.\run-mvp.ps1 -PrepareDemo
```

This builds the application, applies migrations, seeds demo data, starts the backend, and opens the desktop login screen.

After initial preparation, launch with one command:

```powershell
.\run-mvp.ps1
```

Keep the terminal open. Closing the desktop stops the backend started by the launcher. The database remains running. Startup does not automatically start draft campaigns.

### Demo accounts

| Organization | Manager | Analyst |
| --- | --- | --- |
| a | manager@a.example.invalid | analyst@a.example.invalid |
| b | manager@b.example.invalid | analyst@b.example.invalid |

New accounts use `MVP_DEMO_PASSWORD`. Seed reruns preserve existing passwords and history. Seed data includes draft campaigns and sample recipients. Choose campaign dates that include the demonstration time before attempting to start one.

## Run automated tests

From the repository root:

```powershell
.\run-tests.cmd
```

The runner performs a clean test build, configures UTF-8 output, and returns Maven's exit code. Alternatively:

```powershell
.\mvnw.cmd -q clean test
```

Active tests use H2 and require no running MySQL/MariaDB server or external API credentials.

| Test class | Coverage |
| --- | --- |
| CampaignLifecycleTest | Valid transitions, time limits, concurrent starts, empty campaigns, and transaction rollback |
| OrganizationIsolationTest | Cross-organization read/write rejection, ownership checks, and scoped history |
| CampaignResultRulesTest | Outcome calculation, event ordering, expiry, and repeated actions |

The active suite contains 38 test executions, including parameterized cases. Test reports are written under each module's `target/surefire-reports/`.

To run only the campaign lifecycle tests and build their required modules:

```powershell
.\mvnw.cmd -q -pl backend -am "-Dtest=CampaignLifecycleTest" test
```

Additional archived tests, including provider tests, are opt-in:

```powershell
.\mvnw.cmd -q clean test -Parchived-tests
```

Always use `clean` when switching suites to remove previously compiled test classes. The default suite tests business rules and organization isolation; it does not verify a real Gmail/Gemini connection or a running desktop. Keep `archived-tests/` in the repository: the `mvp-db` profile also uses helper sources from that directory for database preparation.

## Real Gmail and Gemini integration

For the real integration demonstration, prepare a separate private configuration with `MVP_PROVIDER_MODE = 'real'`. Configure:

- Database connection and demo settings.
- Gmail OAuth client ID, client secret, and sender/reporting refresh tokens, using the `GMAIL_*_FILE` settings.
- `GMAIL_SENDER` and `GMAIL_REPORTER`.
- `GEMINI_API_KEY` and a `GEMINI_MODEL` available to your account.
- Controlled recipient addresses in `MVP_DEMO_A_RECIPIENTS`.

Keep actual keys, tokens, and passwords in private local files. Use a dedicated database account and replace example connection values with your own settings.

### Provider setup and real demo data

1. Enable Gmail API in a Google Cloud project. Configure the OAuth consent screen, test users, and an OAuth client with its registered redirect URI.
2. Obtain offline OAuth consent and refresh tokens for the controlled sender and reporting mailboxes. The sender requires `https://www.googleapis.com/auth/gmail.send` and `https://www.googleapis.com/auth/gmail.readonly`; the reporting mailbox requires `https://www.googleapis.com/auth/gmail.readonly`. The application uses refresh tokens and does not provide an interactive OAuth callback.
3. Store each OAuth value as a single raw value in its own private UTF-8 file. Set `GMAIL_CLIENT_ID_FILE`, `GMAIL_CLIENT_SECRET_FILE`, `GMAIL_SENDER_REFRESH_TOKEN_FILE`, and `GMAIL_REPORT_REFRESH_TOKEN_FILE` to those paths. Do not put the entire downloaded OAuth JSON in these files.
4. Set your Gemini API key and an account-accessible model in the private configuration. Use `-CheckGemini` during startup to verify generation and review.
5. Use three distinct controlled recipient addresses and a fresh dedicated demo database when preparing real recipient identities. Seed reruns preserve existing users and do not replace their addresses. Keep organization B's sample campaigns in DRAFT because their recipients use `.invalid` addresses.

Create `.mvp-local/mvp.real.psd1` from the configuration example and replace all connection values and placeholders. Import its settings and explicitly prepare the database from the repository root:

```powershell
$settings = Import-PowerShellDataFile .mvp-local/mvp.real.psd1
foreach ($key in $settings.Keys) {
    [Environment]::SetEnvironmentVariable($key, [string]$settings[$key], 'Process')
}
.\mvnw.cmd -q -DskipTests install
.\mvnw.cmd -q -f backend/pom.xml -Pmvp-db compile exec:java '-Dexec.args=migrate'
.\mvnw.cmd -q -f backend/pom.xml -Pmvp-db compile exec:java '-Dexec.args=seed'
```

Migration and seeding do not send email. Once configured and seeded:

```powershell
.\run-mvp.ps1 -Config .mvp-local/mvp.real.psd1
```

Do not use `-PrepareDemo` in real mode: that option is intended for fake-provider setup. An optional `-CheckGemini` startup check verifies generation and review before opening the desktop.

Real mode can send email and process eligible active campaigns. A successful fake-mode run does not prove that real Gmail/Gemini integration works.

## Suggested demonstration

1. Log in as organization A's manager and prepare a campaign.
2. Log in as its assigned analyst and start it.
3. Show a rejected action, such as starting the same campaign again.
4. In real mode, demonstrate recipient activity and the resulting outcome/history.
5. Log in to organization B and show its separate data; use the isolation tests to demonstrate rejected cross-organization access and changes.
6. Run the automated tests and show their results.

For a complete real-provider demonstration, use three recipients and confirm delivery before taking these actions:

- Recipient 1: reply in the original email thread, wait for an AI response, then open the training link. Verify `FAILED` and the conversation/event history.
- Recipient 2: forward the original message as an attachment to `GMAIL_REPORTER`, or attach its downloaded `.eml`. Inline forwarding is insufficient. Verify `SUCCESSFUL_DETECTION` without clicking the link.
- Recipient 3: leave the message untouched until campaign expiry. Verify `NO_RESPONSE`; do not complete the campaign early.

Run the backend, desktop, and link-opening browser on the same computer when using localhost tracking URLs. Restart the application and confirm that results/history remain stored.

To demonstrate an AI service failure, use a separate active real-mode campaign with a confirmed sent recipient. Restart with `-DemoAiFaultResultId <resultId>`, then reply from that recipient. Verify the failed AI attempt and absence of a new sent reply. Restart without that option and explicitly retry the failed work while the campaign remains eligible. This switch simulates a failure only for the selected result.

## Troubleshooting and scope

Logs are stored in `.mvp-local/logs/<run-time>/`. Check `build.log` for build errors and backend/desktop logs for runtime failures. Verify database credentials and availability if readiness fails. If the backend port is busy, stop the conflicting application or configure matching backend and tracking URLs on a free port.

The prototype targets a local Windows demonstration. Advanced training, ratings, moderation, and production deployment are outside the current MVP scope. Automatic email link scanners may register tracking clicks.

Before submission, commit and push the application, tests, configuration examples, and README to the same GitHub repository. Exclude private credentials and retain evidence of the real integration demonstration.
