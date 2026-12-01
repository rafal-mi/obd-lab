# Navigation 3 migration

The Android app owns a saveable NavKey back stack. NavDisplay maps keys to existing screen composables. Home is the root; Android Back and Home actions pop existing entries. Connection, discovery and console state remain outside individual entries. Accelerator Back keeps its existing stop-before-leaving behaviour; busy sessions cannot be popped.

This migration intentionally does not change diagnostic commands, transport lifecycle, recording storage or DTC workflows. Activity recreation restores the destination but does not restore a live adapter connection or in-memory recording; the existing activity-owned session is closed in onDestroy.

## Acceptance checks

- Run `./gradlew :app:testDebugUnitTest :app:assembleDebug`.
- Open each of the five destinations, return via Home/Back, and verify root Back exits.
- Connect the Focus replay, navigate between console, discovery and recordings; verify the connection persists and discovery still advertises 12 PIDs.
- Start an accelerator recording; Back should request stop, not discard an active recording. After saving, Back should return Home.
- Rotate on a destination; confirm the destination is restored and the connection status accurately reflects the existing activity lifecycle.
- Export a discovery report and verify its contents in Downloads.
