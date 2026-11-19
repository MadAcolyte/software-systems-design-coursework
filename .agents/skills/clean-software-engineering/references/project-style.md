# Phishing project style

Updated 2026-11-19. Paths below are relative to the repository root. These are local defaults, not universal Java rules. Recheck actual source before implementing; the repository contains unfinished and inconsistent code.

## Stack and organization

- Maven aggregator with independent `backend` and `desktop` modules and a shared Windows wrapper (`mvnw.cmd`). Java 21 in both modules.
- `backend/pom.xml`: Spring Boot 4.1.2, Spring Web MVC, Spring Data JPA, MySQL runtime, H2 for tests, Lombok 1.18.46. Reuse declared dependencies; do not upgrade versions incidentally.
- Backend code lives in `com.dev.backend`, grouped by feature (`user`, `campaign`, `template`, `organization`, `auth`, `gmail`), with Spring Data interfaces in `repository`. `error` holds the domain exceptions and their global HTTP mapping; `email` holds provider-neutral email types (`OutgoingEmail`, `EmailAddresses`, delivery exceptions).
- `desktop/pom.xml`: JavaFX 21.0.6 controls and FXML, JPMS `module-info.java`, `com.dev.desktop`. Keep persistence and backend dependencies out of desktop UI code.
- No established generic service hierarchy, mapper framework, or DTO layer exists in the current production tree. Add boundaries only when the requested behavior needs them.

## Controllers and persistence

Use `backend/src/main/java/com/dev/backend/user/UserController.java` as the primary style example, with `CampaignController` and `PhishingTemplateController` as supporting examples.

- Concrete `@RestController` classes named for the feature; short, explicit CRUD methods such as `getAllUsers`, `getUserById`, `createUser`, `updateUser`, `deleteUser`.
- Method-level `@GetMapping`, `@PostMapping`, `@PutMapping`, `@DeleteMapping`; plural routes such as `/users`, explicit `@PathVariable("id")`, and `@RequestBody` parameters. Preserve existing route and status contracts. `CampaignController` shows the tidier form: a class-level `@RequestMapping("/campaigns")` and named constants for repeated `@PreAuthorize` expressions.
- All Spring components use constructor injection with `private final` fields. `@Autowired` appears only on the public constructor of a class that also has a package-private test constructor (`AuthService`, `GmailOAuthService`, `GmailSender`, `GmailTokenService`).
- Signal expected failures with the domain exceptions in `com.dev.backend.error`: `InvalidInputException` (400), `PermissionDeniedException` (403), `NotFoundException` (404), `ConflictException` (409). `ApiExceptionHandler` maps them for every controller to `{"error": message}`. Do not use `IllegalStateException`, `IllegalArgumentException` or `SecurityException` for client errors: those stay unhandled and surface as 500, because they indicate bugs. Auth and Gmail OAuth still use `ResponseStatusException`; keep it local to those packages.
- Simple CRUD calls the repository directly and returns an entity or `Iterable<Entity>`. Prefer direct returns and a short local variable when an operation needs several steps. Do not add `ResponseEntity`, DTOs, interfaces, or forwarding services without a concrete contract, security, or orchestration need.
- Repository names end in `Repo` and extend `JpaRepository`. Match its identifier generic to the entity identifier and respect the actual lookup return type; do not copy erroneous signatures.
- Domain operations stay named and explicit: campaign start/pause/complete delegate to entity behavior, then persist. Multiple writes or consistency requirements may justify a transactional application boundary.
- Correctness remains necessary: handle missing records deliberately, use the path ID consistently during updates, and preserve secret-field serialization restrictions. Entity exposure is not permission to expose sensitive data or accept arbitrary privileged fields.

## Domain model and Java formatting

Examples: `Campaign.java`, `CampaignAccess.java`, `CampaignResult.java`, `User.java`, `CredentialVerifier.java` under `backend/src/main/java/com/dev/backend`.

- Four-space indentation, braces on the declaration line, PascalCase types, lowerCamelCase methods/fields, UPPER_SNAKE_CASE enum values and constants. English identifiers and explanatory comments.
- Use descriptive domain names and ordinary explicit statements. Most local variable types are explicit; use `var` only where it remains immediately clear. Follow nearby imports; wildcard imports exist, but unused imports and inconsistent whitespace are not conventions to reproduce.
- JPA uses `jakarta.persistence`, private fields, explicit table/join mappings, `Long` identifiers, `Instant` timestamps, and `@Enumerated(EnumType.STRING)` for domain enums. ID generation differs by entity; do not add `@GeneratedValue` indiscriminately.
- Entities use Lombok `@Getter`, selective field `@Setter`, protected no-argument persistence constructors, and explicit meaningful constructors. Avoid blanket `@Data`, builders, or setters that bypass lifecycle invariants.
- Keep behavior in domain objects when it protects their state. `Campaign` exposes `update`, `start`, `pause`, and `complete` and checks its own status (`requireActive`, `requireDeletableBy`, `requireSingleOrganization`); `CampaignAccess` holds the role and organization checks. Validate before mutating and retain defensive copies where collections must be protected.
- `CampaignStatus` describes a campaign; `ParticipantState` describes one participant. Enum values are stored by name, so renaming a value needs a data update.
- Email sending goes through `GmailSender.send(organizationId, OutgoingEmail)`. It throws `MessageNotSentException` when Gmail was never called and `DeliveryOutcomeUnknownException` when Gmail may have accepted the message; the delivery worker records FAILED or UNKNOWN accordingly and never retries automatically. `EmailAddresses` is the single address-validation rule.
- Keep concise Javadoc for meaningful contracts and comments explaining rationale, such as validation before mutation or password timing behavior. Do not add comments narrating obvious CRUD operations.
- Controllers receive the verified user through Spring Security. Use that identity for organization and role checks.

## Desktop

- JavaFX application and launcher, FXML controllers with `@FXML` fields/handlers, and views under `desktop/src/main/resources/mvp`.
- Match nearby FXML layout and resource conventions when editing views. Verify resource paths, `fx:controller`, handler names, and JPMS `opens` against actual classes before claiming a screen works.
- The desktop starts at the login form. Managers reach assignments and results from the main screen. The older shell and assigned-simulations views are prototypes.

## Verification and evidence limits

- Use JUnit Jupiter, descriptive lowerCamelCase test names, standard assertions and small fixture helpers as in `CredentialVerifierTest` and campaign domain tests.
- Existing endpoint tests show MockMvc, `@SpringBootTest`, `@ActiveProfiles("test")`, `@Transactional`, and EntityManager fixtures. Reuse these tools when applicable, but verify test targets exist.
- From the root, use `.\mvnw.cmd -pl backend test` for backend tests, or `.\mvnw.cmd -pl backend "-Dtest=CredentialVerifierTest" test` for a focused class. Use `.\mvnw.cmd test` across modules and `.\mvnw.cmd -pl desktop compile` for desktop compilation. Only report checks actually executed; a focused test still requires compiling the module's test sources. When building with JDK 23 or newer instead of Java 21, add `-Dmaven.compiler.proc=full`; otherwise javac skips Lombok and a clean compile fails with missing getters.
- User and template repository IDs are Long. Scope directory and administration lookups to the authenticated organization.
- CampaignEndpointsTest exercises the bearer-authenticated HTTP contract against H2. Use the persisted scenarios alongside the mocked authorization tests.
