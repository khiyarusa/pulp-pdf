---
name: android-compose
description: Android Kotlin Jetpack Compose development for Pulp: UI, state, RTL/Persian, accessibility, performance.
---
# Android Compose (Pulp)
- Kotlin + Jetpack Compose, Material 3, single-activity. Follow existing module boundaries: app, core/common (pure JVM logic), core/ui, feature modules. Pure logic goes in core/common with JVM unit tests; Android/Compose code stays thin.
- State: hoist state, immutable UI state, StateFlow from ViewModels, collectAsStateWithLifecycle. No business logic in composables. Avoid recomposition storms: stable params, remember derived values, keys in lazy lists, defer reads with lambdas.
- RTL/Persian first-class: use start/end not left/right, test fa locale and bidi text (forms, notes, search), keep strings in resources (values + values-fa), never hardcode user text.
- Accessibility: 48dp+ touch targets, contentDescription on icon actions, semantics for custom views, large-font and TalkBack sanity.
- Offline-first, privacy: no INTERNET permission, no telemetry/accounts/cloud unless Amin explicitly orders. Preserve existing permissions.
- Verify with compile + lint + tests on GitHub Actions for heavy builds; local moz1 is weak (1.9GB RAM), do not run full Gradle release builds locally.
