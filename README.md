# OBD Lab

**Vehicle diagnostics and live engine monitoring on Android.**

An independent Android application built with Kotlin and Jetpack Compose, connecting to ELM327-compatible diagnostic interfaces over Bluetooth Classic and USB serial. An integrated simulator allows exploration without a vehicle or external hardware.

![Kotlin](https://img.shields.io/badge/Kotlin-Android-7F52FF?logo=kotlin&logoColor=white)
![Jetpack Compose](https://img.shields.io/badge/UI-Jetpack%20Compose-4285F4?logo=jetpackcompose&logoColor=white)
![OBD-II](https://img.shields.io/badge/Protocol-OBD--II-167D9A)
![Android](https://img.shields.io/badge/Android-API%2024%2B-3DDC84?logo=android&logoColor=white)

## Application screenshots

Captured on a physical Android device using the integrated synthetic vehicle simulator.

| Live engine dashboard | Diagnostic console |
| :---: | :---: |
| <img src="docs/screenshots/dashboard.jpg" width="300" alt="Vehicle dashboard displaying 1117 RPM from PID 010C"> | <img src="docs/screenshots/diagnostic-console.jpg" width="300" alt="Diagnostic console decoding response 41 0C 1A 90 as 1700 RPM"> |
| Live RPM and connection status | Raw command and response inspection |

| Accelerator recording | Combined accelerator signals |
| :---: | :---: |
| <img src="docs/screenshots/accelerator-recording.jpg" width="300" alt="Accelerator recording with live PID readings and sampling statistics"> | <img src="docs/screenshots/accelerator-signals.jpg" width="300" alt="Combined accelerator signal plot over the latest 20 seconds"> |
| Raw values, percentages and sampling rates | Multichannel time-series visualization |

## Features

| Feature | Description |
| --- | --- |
| Vehicle dashboard | Connection status and live engine RPM with a custom Canvas tachometer |
| Vehicle discovery | Inspect supported OBD-II PIDs and ECU capabilities |
| Fault codes | Read diagnostic trouble codes |
| Accelerator diagnostics | Record and inspect accelerator pedal signals |
| Diagnostic console | Send supported read-only AT and OBD-II commands and inspect raw responses |
| Recorded files | Review saved diagnostic recordings |
| Integrated simulator | Explore diagnostic workflows with synthetic data or selected Ford Focus 2007 replay responses |

## Try it without a vehicle

No ELM327 adapter, Bluetooth connection or external emulator is required for the built-in simulator.

1. Build and install the app using the instructions below.
2. Open **Connect adapter**.
3. Select **Connect simulator**.
4. Return to the dashboard and observe the changing engine RPM.
5. Explore vehicle discovery, accelerator diagnostics and the diagnostic console.

In the console, send `010C` to request engine speed. For example, the response `41 0C 0D 48` represents 850 RPM, decoded as `(256 × 13 + 72) / 4`.

The synthetic simulator generates demonstration data, not actual vehicle measurements. The separate Focus 2007 replay profile reproduces selected captured responses and does not provide a recorded RPM trace.

## Architecture

```mermaid
flowchart TD
    UI["Jetpack Compose UI · Navigation 3"] --> SM["DiagnosticSessionManager"]
    SM --> ES["ElmSession · command / response framing"]
    ES --> OT["ObdTransport"]
    OT --> BT["Bluetooth Classic RFCOMM"]
    OT --> USB["USB serial"]
    OT --> SIM["In-process simulator"]
    BT --> EXT["ELM327 adapter or Rust emulator"]
    USB --> HW["USB diagnostic adapter"]
    SM --> DEC["PID decoding"]
    DEC --> UI
```

The diagnostic session manager owns the transport and reserves it for exclusive diagnostic operations. Connection state and operation status are exposed through StateFlow. The ELM session handles carriage-return-terminated commands and prompt-delimited responses independently of the physical transport.

The dashboard polls engine speed while visible and the activity is started, reusing the existing session and PID decoder. Polling stops scheduling new requests when the dashboard is left; an in-flight transaction is allowed to finish to preserve protocol framing.

## Technology stack

- **Android:** Kotlin, Jetpack Compose, Material 3, Navigation 3, Canvas.
- **Concurrency and state:** Kotlin Coroutines, StateFlow, Mutex, lifecycle-aware polling.
- **Communication:** Bluetooth Classic SPP/RFCOMM, Android USB Host, USB serial.
- **Diagnostics:** ELM327/STN command framing, OBD-II PID decoding and diagnostic trouble codes.
- **Testing:** JVM unit tests, internal simulation and external Bluetooth integration testing.

## Build and run

Use Android Studio with the Android SDK required by the project's Gradle configuration (currently compile SDK 37), or the Gradle wrapper on a configured development machine. Minimum Android API level: 24.

```bash
git clone https://github.com/rafal-mi/obd-lab.git
cd obd-lab
./gradlew :app:testDebugUnitTest :app:assembleDebug
```

To install on a connected Android device with USB debugging enabled:

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

For physical diagnostics, pair a compatible Bluetooth Classic adapter in Android settings or attach a supported USB serial adapter. Open **Connect adapter** and select the device, granting permissions when requested.

## External automotive laboratory

OBD Lab is part of a broader automotive software project.

- [ELM327 emulator in Rust](https://github.com/rafal-mi/elm327-rust) — Linux-based emulator with RFCOMM communication, used to test the Android application's external Bluetooth transport.
- [Automotive ECU in Rust](https://github.com/rafal-mi/automotive-ecu-rust) — complementary embedded automotive development project.

The external Rust emulator is optional and is not required for the standalone Android demo. Future work includes connecting the emulator to an independent simulated ECU using Linux SocketCAN, and exploring Android Automotive OS and VHAL.

## Project status

Active development. The Android dashboard and external Bluetooth connection have been tested on a physical Android device. Google Play publication is planned, not yet available.

The application is a diagnostic development tool, not a substitute for professional vehicle fault diagnosis. Supported data depends on the vehicle and adapter.
