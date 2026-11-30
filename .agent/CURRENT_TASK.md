# Current Task

- **Issue:** [#267](https://github.com/garanj/drytoast/issues/267) — `docs(agent,ci): codify post-v0.3.0 audit guardrails and automated architecture checks`
- **Branch:** `refactor/267-audit-guardrails-and-ci-checks`
- **Status:** PR Open / Awaiting Review

## Checklist
- [x] Update `AGENTS.md` with Prime Invariant #7 (Atomic RMW Persistence & Headless Receiver Completeness), semantic token & i18n/BiDi/`fontScale` rules, shared `*ContractTest` & Robolectric lifecycle rules, ~600 LOC modularity ceiling, and `verifyArchitectureGuardrails` gate.
- [x] Update `.agent/STANDARDS.md` with Concurrency, Persistence & Receiver Hardening (§5), Contract Testing, Robolectric Lifecycle & Modularity (§6), and i18n/BiDi/Foldable standards.
- [x] Update `.agent/skills/compose-m3-ui/SKILL.md` with `Color.Black`/`Color.White` token rules and i18n/BiDi/`fontScale`/foldable audit checks.
- [x] Add `./gradlew verifyArchitectureGuardrails` in root `build.gradle.kts` and wire it into `.github/workflows/ci.yml`.
- [x] Verify `./gradlew spotlessCheck verifyArchitectureGuardrails` locally, push branch, and open PR (`Closes #267`) assigned to `garanj`.
