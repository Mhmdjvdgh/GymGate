# GymGate

Android gym access-control kiosk with a first-run setup wizard, Windows panel pairing, local face enrollment/recognition, and standalone entry/exit attendance.

## First-run setup

The app asks whether the gym has a Windows management system.

### Windows-connected mode
1. The Windows management app displays a one-time pairing QR from its **Add device** screen.
2. The Android app scans it and validates the payload.
3. The Android app exchanges the pairing token with the Windows panel and stores the issued device token.
4. The operator selects the phone's role: entry + exit (default), entry only, or exit only.
5. Attendance events are stored locally and synced to the Windows panel; failed deliveries stay queued and are retried automatically.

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

The QR must use HTTPS, contain a 24+ character pairing token, use version 1, and be unexpired.

Windows panel HTTP API (HTTPS only, JSON):

- `POST {serverUrl}/api/gymgate/v1/pair`
  - Body: `{ "version": 1, "pairingToken": "...", "deviceId": "...", "deviceName": "...", "role": "entry_exit|entry_only|exit_only", "lockerProtocolId": null }`
  - Expected `2xx` response: `{ "deviceToken": "...", "gymName": "Example Gym" }`
  - The returned `deviceToken` is used as `Authorization: Bearer <token>` for later calls.
- `POST {serverUrl}/api/gymgate/v1/attendance`
  - Bearer-authenticated.
  - Body: `{ "deviceId": "...", "memberId": "1", "memberName": "Ali", "event": "entry|exit", "timestamp": 1767170000000, "similarity": 0.82 }`
  - `2xx` or `409` (duplicate) marks the queued event as synced.
- `GET {serverUrl}/api/gymgate/v1/health`
  - Bearer-authenticated connectivity check; `2xx` means the panel is reachable.

If pairing cannot be reached, the app offers to save the QR configuration offline; events are stored locally and queued for when the panel becomes available. The Windows application must implement the API above for live sync.

The locker role is intentionally unavailable until a specific locker protocol adapter is implemented and tested in the Android app.

### Standalone mode
Standalone mode is for entry/exit without a computer. The operator chooses one phone or a planned multi-phone setup, then selects entry + exit, entry only, or exit only.

- Every recognized member produces one attendance action per appearance (face must leave the frame before the next action).
- Entry + exit toggles inside/outside state.
- Entry only ignores members already inside; exit only requires the member to be inside first.
- Today's entries/exits/inside count and the recent attendance log are available from the kiosk screen.
- Multi-phone local server hosting, client pairing, and synchronization are not implemented yet; only the primary phone records real attendance.

## Implemented
- Persian RTL Material 3 interface, Vazirmatn font, light/dark/system theme with persistent selection and exact GymInfo palette.
- First-run deployment choice and setup screens with safe-area handling.
- QR scanning and strict validation of the documented Windows pairing payload.
- Windows pair API call, device token storage, attendance upload queue with retry, and connection status.
- Standalone one-phone setup with role-aware entry/exit attendance, member state, today summary, and attendance log.
- CameraX front camera, ML Kit face detection, TensorFlow Lite face embeddings.
- Five-sample enrollment, local Room database (v2 with non-destructive migration), AES-GCM encryption via Android Keystore.
- Member list with inside/outside state, deletion confirmation, and battery status.
- Fixed release signing key configured through GitHub Actions Secrets (not committed).

## Build
Gradle downloads the pinned `intel0095_float32.tflite` model and Vazirmatn fonts during `preBuild` and validates them. GitHub Actions builds the signed debug APK with the repository's fixed keystore secrets.

## Limitations and safety
- Windows API pairing/sync is implemented against the contract documented above; the Windows panel must implement those endpoints. Offline events queue locally until it does.
- Multi-device standalone synchronization and locker allocation are not implemented.
- No liveness/anti-spoofing detection exists. Do not connect this prototype directly to a physical gate or rely on face matching as the only security control.
- Face threshold and accuracy require real-device validation.
- The app can display battery state but cannot control the phone charging circuit.
- Obtain informed consent, provide a non-biometric alternative, restrict access to biometric data, and define retention/deletion policies.
