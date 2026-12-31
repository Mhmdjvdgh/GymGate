# GymGate

Android gym access-control prototype with a first-run setup wizard, QR pairing configuration, local face enrollment/matching, and GitHub Actions build.

## First-run setup

The app asks whether the gym has a Windows management system.

### Windows-connected mode
1. The Windows management app displays a one-time pairing QR from its **Add device** screen.
2. The Android app scans it.
3. The operator selects the phone's initial role: entry + exit (default), entry only, or exit only.
4. Remaining device configuration is intended to be managed from Windows.

QR payload contract (JSON):

```json
{
  "version": 1,
  "serverUrl": "https://gym-server.example",
  "pairingToken": "one-time-random-token-at-least-24-characters",
  "gymName": "Example Gym",
  "expiresAtEpochSeconds": 1893456000,
  "lockerProtocolId": null
}
```

The QR must use HTTPS, contain a 24+ character pairing token, use version 1, and be unexpired. This app currently validates and stores the QR configuration only. Windows API pairing, token redemption, device authentication, and live connectivity checks are not implemented yet. The Windows app must generate this exact payload contract.

The locker role is intentionally unavailable. It must not be enabled until a specific locker protocol adapter is implemented and tested in the Android app.

### Standalone mode
Standalone mode is for entry/exit only. The operator chooses one phone or a planned multi-phone setup, then selects entry + exit, entry only, or exit only. For multiple phones, the app recommends using the strongest/reliable phone as the primary device. Multi-phone local server hosting, client pairing, and synchronization are not implemented yet; only the primary phone should be used for real attendance until that work is complete. Locker management is not offered in standalone mode.

## Implemented
- First-run deployment choice and setup screens.
- QR scanning and strict validation of the documented Windows pairing payload.
- Device-role selection and local persistence of setup configuration.
- Standalone one-phone setup and warning for unsupported multi-phone deployment.
- CameraX front camera, ML Kit face detection, TensorFlow Lite face embeddings.
- Five-sample enrollment, local Room database, AES-GCM encryption via Android Keystore.
- Member list/deletion and battery status.
- Material-based interface.

## Build
Gradle downloads the pinned `intel0095_float32.tflite` model during `preBuild` and validates its TFL3 header. GitHub Actions builds the debug APK.

## Limitations and safety
- QR setup is not yet connected to a Windows backend.
- Attendance event recording, server-side debounce, multi-device synchronization, standalone LAN server mode, and locker allocation are not implemented.
- No locker protocol is supported in this build.
- No liveness/anti-spoofing detection exists. Do not connect this prototype directly to a physical gate or rely on face matching as the only security control.
- Face threshold and accuracy require real-device validation.
- The app can display battery state but cannot control the phone charging circuit.
- Obtain informed consent, provide a non-biometric alternative, restrict access to biometric data, and define retention/deletion policies.
