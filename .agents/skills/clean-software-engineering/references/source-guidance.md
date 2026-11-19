# Source grounding

## DevCom principles

Source: [How to Write Clean Code: Principles, Practices, and Tools](https://devcom.com/tech-blog/clean-code-principles-best-practices/), read 2026-11-10.

Apply these principles pragmatically:

- Build the simplest solution to current requirements; omit speculative features.
- Give units cohesive responsibilities and distinguish orchestration from implementation details.
- Centralize duplicated business knowledge when it truly represents the same rule.
- Use concise, meaningful names and domain constants for meaningful policies or units.
- Keep comments that explain constraints and reasoning; remove obsolete or redundant narration.
- Separate business decisions from storage and transport mechanics.
- Improve touched code incrementally and verify behavior with focused automated checks.
- Keep changes coherent and reviewable.

Avoid mechanical application: excessive extraction, premature abstraction, verbose names, and constants for every literal can make code harder to understand. Keep a coherent workflow together when splitting it adds navigation without clarity.

The requirements gate, pragmatic OOP guidance, security checks, and delivery workflow in SKILL.md are tailored operating rules, not quotations or claims made by this article.

## Boy Scout Rule

Source: [The Boy Scout Rule — Dr. Milan Milanović, Laws of Software Engineering](https://lawsofsoftwareengineering.com/laws/boy-scout-rule/), read 2026-11-10.

Improve the area being changed through small, incremental cleanups. Favor concrete maintainability improvements over large rewrites or a pursuit of perfection. The scope limits and no-quota rule in SKILL.md adapt this principle to focused engineering tasks. The expanded code-explanation guidance is a separate user requirement.

## Java examples

Source: [Victorcorcos/clean-code, java](https://github.com/Victorcorcos/clean-code/tree/main/java).
Reviewed revision: `5284d387800d11a39ddbf4540e70e71d4e498a65`.

Use the examples as teaching material, not verified production templates. Consult java-examples.md for the inspected files and their limitations. Preserve intended behavior when applying an example, even when the source's own "after" version fails to do so.
