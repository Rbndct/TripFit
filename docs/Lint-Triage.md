# Lint triage (lintDebug)

0 errors. Warnings went from 55 to 29. No `lint.xml` suppression is used.

Fixed: `Overdraw` (17 of 20: the theme now paints `colorSurface` as the window background, so screen roots no longer repaint it), `UnusedResources` (7 removed), `DisableBaselineAlignment` (3).

Kept, with reasons:

| Id | Count | Reason |
|---|---|---|
| Overdraw | 3 | `item_place_result`, `item_setting`, `view_toolbar` are rows or included views that paint a surface on purpose. |
| UnusedAttribute | 5 | `accessibilityHeading` (API 28) and `tooltipText` (API 26) are ignored harmlessly on minSdk 24 and help newer devices. |
| NotifyDataSetChanged | 5 | Adapters replace the whole list on each submit. Moving to DiffUtil is a refactor, not a cheap fix. |
| GradleDependency, NewerVersionAvailable, AndroidGradlePluginVersion | 9 | Dependency upgrades (Room, Retrofit 3, OkHttp 5, AGP, Gradle) can break the build. Handle them separately. |
| DrawAllocation | 2 | `BarcodeStripView` allocates in `onDraw`. It is a small decorative view. Preallocating is a separate cleanup. |
| UseCompoundDrawables | 2 | The layouts have extra children or click targets that a compound drawable would not keep. |
| InflateParams | 1 | `AddExpenseDialog` inflates into an `AlertDialog`, where there is no parent to pass. |
| TypographyDashes | 1 | False positive: the hyphens are in the ISO date example `2026-12-01`. |
| AlwaysShowAction | 1 | The Weather action is intentionally always visible in the itinerary menu. |
