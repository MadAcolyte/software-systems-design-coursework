# Java example guide

Read alongside the actual project constraints. These notes refer to the inspected [Java source directory at revision 5284d38](https://github.com/Victorcorcos/clean-code/tree/5284d387800d11a39ddbf4540e70e71d4e498a65/java). The code below is an original illustration of the same principles, not a copied repository implementation.

## Example selection

| Repository file | Useful lesson | Application constraint |
| --- | --- | --- |
| GoodNomenclatures.java | Reveal intent through names | Its factorial example does not establish a negative-input or overflow contract. |
| AvoidHadoukenIfs.java | Use guard clauses to expose the normal path | Preserve validation order and side effects. |
| AvoidNegativeConditionals.java | Prefer readable predicates | A negated guard is still appropriate; do not mechanically ban negation. |
| EncapsulateConditionals.java | Name a meaningful business predicate | Avoid extracting obvious one-use comparisons merely to create methods. |
| UseVerticalFormatting.java | Keep callers and related helpers near one another | Follow language and project conventions. |
| Dry.java | Consolidate genuinely shared behavior | Similar syntax does not prove shared business meaning. |
| Yagni.java | Omit unused speculative fields | Required behavior and compatibility are not speculative. |
| BoyScoutRule.java | Make small local improvements | Avoid unrelated cleanup. |
| AvoidComments.java | Express intent in code | Retain rationale, compatibility, and safety explanations. |
| AvoidFlagArguments.java | Make behavior-changing modes clear | Its replacement uses strings; prefer a typed enum or separate operations when suitable. |
| Srp.java | Separate named workflow steps | Its manual JSON construction does not escape strings; use a serializer. Output statements simulate persistence and email. |
| Kiss.java | Flatten conditional structure | The sample changes behavior at exactly 200: the original yields 160, the replacement 180. Preserve the correct boundary. |
| DeleteCode.java | Examine unnecessary complexity | The sample removes notification opt-out checks. Never reproduce that change when preferences remain required. |

## Example: preserve opt-outs while clarifying flow

Assumed contract for this illustration: an immutable preferences value is supplied, each enabled channel is invoked once, and transport failures propagate. Establish the real contract with the user before adapting it.

Before:

```java
void notifyCustomer(Preferences p, String text) {
    if (p.emailEnabled()) {
        email.send(text);
        if (p.smsEnabled()) {
            sms.send(text);
        }
    } else {
        if (p.smsEnabled()) {
            sms.send(text);
        }
    }
}
```

After:

```java
void notifyCustomer(Preferences preferences, String message) {
    if (preferences.emailEnabled()) {
        email.send(message);
    }
    if (preferences.smsEnabled()) {
        sms.send(message);
    }
}
```

The result is easier to scan and preserves both preference checks. Verify all four preference combinations and the agreed failure behavior. Do not add a channel factory or strategy hierarchy unless current requirements justify it.

## Example: replace an opaque behavioral flag

For a real multi-mode operation, replace a call such as `export(report, true)` with `export(report, ExportFormat.CSV)` when CSV is the established meaning of that flag. Use an enum to make valid modes explicit, or use `exportCsv(report)` when separate operations are clearer. Do not replace a boolean with an unchecked string merely because the source example does so.

## Applying examples to other languages

Preserve the lesson rather than the syntax. In Rust, use suitable enums, ownership, and Result handling without Java-style inheritance. In Python, keep straightforward functions or cohesive classes as appropriate. In all languages, choose a structure a maintainer can trace and test.
