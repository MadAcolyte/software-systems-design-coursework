# Active tests

Run from the repository root on Windows: .\run-tests.cmd

- backend: OrganizationIsolationTest and CampaignLifecycleTest, with TwoOrganizationFixture.
- core: CampaignResultRulesTest.

These complete classes include all five scenarios shown in the review screenshot.
Maven uses tests/<module>/java as each module's test source directory.
Tests use an in-memory H2 database and require no external services.

Other tests and resources are in archived-tests/<module>. Run them with:
./mvnw.cmd clean test -Parchived-tests

Always use clean when switching suites, to remove previously compiled test classes.
Database and JavaFX profiles can be combined with -Parchived-tests.
The backend mvp-db profile automatically uses the archived helper sources.
Archived PowerShell and Python checks are in archived-tests/scripts.

Each active test prints: [HH:mm:ss.SSS] [TYPE] Lithuanian scenario description PASSED/FAILED.
PASSED is green, FAILED is red; SKIPPED and ABORTED are yellow.
ANSI colors are supported by IntelliJ Terminal and Windows Terminal.
Parameterized invocations include their display name.
The Windows runner uses UTF-8 for the console, Maven and test JVMs, restores
the console code page afterwards, and returns Maven's exit code.
Active backend tests disable library logging through logback-test.xml.
Maven failure diagnostics remain visible if a test or compilation fails.
Direct Maven execution is also supported: ./mvnw.cmd -q clean test
For Lithuanian characters, use a UTF-8 terminal (chcp 65001 on Windows).
Scenario types are assigned with JUnit @Tag on each test method:
IPRASTAS (displayed with Lithuanian spelling): normal behavior;
KONFLIKTINIS: competing actions; KLAIDOS: invalid input or rollback;
IZOLIAVIMO: organization/access separation; RIBINIS: time boundaries.
Each test has one primary type, including each parameterized invocation.