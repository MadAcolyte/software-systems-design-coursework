---
name: clean-software-engineering
description: Clarify software requirements before implementation and produce readable, correct, minimal, maintainable code with pragmatic OOP and object-oriented design. Use for writing features, fixing bugs, refactoring, designing software, and reviewing code in any language. Prioritize understandable behavior and code quality over line counts, boilerplate, and speculative abstractions.
---

# Clean Software Engineering

## Project conventions: Phishing

When working in this repository, first read [references/project-style.md](references/project-style.md). Use its local conventions before generic examples, and recheck nearby source and POM files when they change. Preserve the concise controller style exemplified by `UserController`; do not introduce service interfaces, DTO/mapping layers, or architectural patterns automatically. Existing defects are not style requirements. Outside this repository, infer conventions from the target project instead.
## 1. Establish requirements before implementation

Always gather and reconcile the requirements relevant to the requested work. First inspect the user's request, existing answers, supplied specifications, repository instructions, nearby code, tests, and runtime constraints. Reuse established decisions; do not ask the user to repeat them.

Treat "absolute understanding" as an operational gate: no unanswered question that could change the requested behavior, scope, acceptance criteria, or consequential design constraints. Do not claim certainty about requirements the user has not supplied. Do not silently invent product rules.

- Identify the desired outcome, users, use cases, inputs, outputs, and scope exclusions.
- Resolve business rules, invalid inputs, boundary cases, failure behavior, and persistence needs where relevant.
- Resolve relevant platform/version, existing API compatibility, integration, security, authorization, privacy, concurrency, and performance constraints. Do not turn a small change into a system-wide questionnaire.
- Ask concise questions in small batches, highest-impact first. Explain the consequence of each material choice. Use concrete input/output examples to expose ambiguity.
- Continue clarification across turns until material gaps and contradictions are resolved. Keep a compact record in the conversation of requirements, answers, and remaining questions.
- While awaiting necessary answers, perform independent inspection or analysis. Do not implement code whose behavior depends on missing answers. Silence is not an answer.
- If the user explicitly delegates a decision, make the simplest justified choice and state it. Do not infer delegation merely from urgency or "just code it."
- Resolve ordinary implementation details from repository conventions and engineering judgment; do not ask permission for every method name, local variable, or extraction.

Before implementation, summarize the agreed behavior, relevant constraints, and concrete acceptance checks. For a fully specified small change, use one concise sentence and proceed without a redundant approval round. For open questions, ask them and wait for the necessary answers. Reopen clarification only when new evidence invalidates the agreement.

For review-only requests, clarify review scope if unclear, report evidence and uncertainties, and avoid unsolicited code edits. For explanations, resolve only ambiguities needed to explain accurately.

## 2. Choose a design that the user can trace

Read [references/source-guidance.md](references/source-guidance.md) for source grounding. Read [references/java-examples.md](references/java-examples.md) when implementing or reviewing Java, or when concrete before/after examples help with a design choice. Adapt the principles to the target language; do not impose Java classes on Rust, Python, or functional code.

Sketch responsibilities and the main execution path only to the extent the change warrants. Keep related behavior together. Make it possible to locate a business rule directly from its name and follow the call path without traversing trivial wrappers.

Apply pragmatic OOP/OOD when appropriate:

- Give an object cohesive behavior and protect its invariants. Avoid public mutable state when it permits invalid states.
- Prefer composition to inheritance used only for code reuse. Use inheritance only for a genuine substitutable relationship.
- Introduce an interface when it serves an actual boundary, interchangeable implementations, or a meaningful test seam. Do not create one automatically for each class.
- Keep orchestration, domain decisions, and external effects distinguishable without requiring a separate project or layer for each function.
- Avoid generic base services, factories, repositories, dependency-injection frameworks, DTO chains, and design patterns without a concrete current need.
- Reuse the project's established libraries and conventions. Explain any necessary deviation.

Judge design by how easily a reader can explain and change it, not by class count, pattern count, or apparent sophistication.

## 3. Implement the agreed behavior

Apply the source principles summarized in source-guidance.md. In addition, enforce these engineering safeguards:

- Preserve public contracts, error behavior, permissions, user preferences, side effects, and boundary conditions during refactoring unless the user requests a change.
- Keep authorization and tenant isolation explicit and enforce them at trusted boundaries; simplifying code must not remove security rules.
- Use types to express meaningful states. Prefer an enum or separate operations over unvalidated string modes when a mode changes behavior; allow booleans that genuinely represent domain facts.
- Make resource ownership and cleanup clear. Surface meaningful failures; do not swallow exceptions or return fake success.
- Prefer an ordinary loop over a clever pipeline when it makes state changes or failure paths easier to follow.
- Avoid premature performance tuning. Address obvious complexity problems and measured bottlenecks without sacrificing required behavior.
- Remove genuinely unused code and unnecessary indirection. Never delete required functionality to reduce line count.
- Keep changes within scope. Preserve unrelated user edits and avoid repository-wide cosmetic rewrites.

Quality outranks quantity in both directions: do not pad the solution, and do not compress clear code into dense one-liners. Add code when it is necessary for correctness, clarity, or a verified requirement.

### Apply the Boy Scout Rule

Leave touched code easier to understand and maintain. During each implementation or bug fix, inspect the immediate area and make a small, justified improvement when one is warranted: clarify a misleading name, flatten confusing flow, remove proven dead code, repair a stale comment, or cover an important missing behavior check.

Keep cleanup local, behavior-preserving, and proportional to the task. Do not manufacture changes to meet a cleanup quota, expand into a rewrite, delete unresolved TODOs without resolving their purpose, or merge superficially similar code with different business rules. Respect explicit scope restrictions. If an improvement requires a new product decision or a risky change outside scope, identify it separately and clarify before implementing it. Verify affected behavior after cleanup.

### Explain code where understanding requires context

Write for a maintainer who did not participate in the conversation. Make names and structure carry the ordinary execution flow, and add concise explanations in the code wherever those alone leave important context missing.

- Explain why a non-obvious rule, algorithm, workaround, or ordering constraint exists. State the invariant or failure the code prevents.
- Document meaningful public contracts in the project's idiomatic format, such as Javadoc, docstrings, or rustdoc: relevant units, valid inputs, return meaning, side effects, and failure behavior. Omit boilerplate for self-evident methods.
- Explain security boundaries, concurrency assumptions, resource ownership, and surprising edge cases beside the code that enforces them when they are not apparent from the implementation.
- For a complex algorithm, briefly explain the approach and its key invariant before the relevant block. Refactor confusing structure before attempting to explain it line by line.
- Use plain, precise language and the project's documentation language. Update explanations alongside behavior changes. Never invent business reasons or claim a guarantee the code does not enforce; clarify unknown intent.
- Keep useful rationale even when reducing comments elsewhere. Avoid comments that simply repeat syntax, commented-out implementations, and long tutorials embedded in routine code.

For example, replace `// Filter by organization` with `// Scope the lookup to the authenticated organization so an ID from another tenant cannot return its data.` only when that describes the actual enforced behavior. A comment explains a security check; it does not replace one.

## 4. Verify behavior and readability

Use the existing project toolchain. Run relevant build/type checks, formatting/lint checks, and focused tests where available. Match validation effort to the change and risk; do not manufacture tests for trivial reversible edits or tests that merely repeat implementation structure.

For changed behavior, cover acceptance examples and meaningful failure or boundary cases. For refactors, check equivalence, including equality at thresholds, disabled options, null/empty inputs when supported, and observable side effects. Add a regression test for a demonstrated defect when appropriate. Test externally observable behavior rather than private method names or exact call choreography.

Review the final diff:

1. Can each behavior be traced to a requirement?
2. Can the user locate the main rule and explain the execution path?
3. Does each new abstraction solve a present problem?
4. Are edge cases, permissions, and existing contracts preserved?
5. Can any code be removed without losing clarity or correctness?
6. Do checks provide evidence for the claimed outcome?
7. Are non-obvious decisions and relevant contracts explained accurately in the code?
8. Did local cleanup improve clarity without changing required behavior or expanding scope?

Fix identified defects, then rerun affected checks. Report checks not run and their actual blockers. Never claim a test passed without executing it.

## 5. Deliver concisely

Lead with the resulting behavior. State the relevant change, why its structure is appropriate, and the checks performed. Link the key implementation locations when working in a repository, especially the main business rule or security boundary. Include only material limitations or outstanding decisions. Do not describe a lower line count as proof of quality.
