# Fault log manager

Read-only scan of services 03, 07, 0A. CAN protocol only; spaced ISO-TP single frames with 11- or 29-bit headers. CAN count byte precedes two-byte codes. Multi-frame and non-CAN responses are retained raw and reported as unsupported, not interpreted as empty. No code clearing, manufacturer-specific scans or complete DTC description database. Scan state survives navigation but not activity recreation. Synthetic simulator returns explicit zero counts; Focus replay returns NO DATA; external simulator may return ?. No positive synthetic P0172 transport scenario yet.

## Debugging

Run ./gradlew :app:testDebugUnitTest :app:assembleDebug.
Connect synthetic simulator, open Fault codes, Scan: expect 7E8 02 43 00, 7E8 02 47 00, 7E8 02 4A 00. Each should report zero codes for that ECU.
Repeat with Focus replay: expect NO DATA, not zero codes.
Repeat with external Bluetooth simulator: expect adapter rejection if it still returns ?. Inspect adb logcat -s ElmSession for TX/RX.
Parser unit test pendingP0172 decodes 7E8 04 47 01 01 72 as pending P0172. The external Rust simulator will supply that scenario in a separate PR.
