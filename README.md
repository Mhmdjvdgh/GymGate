# GymGate

Android-native gym reception kiosk with local face detection, face matching and member enrollment.

## Implemented in this branch

- CameraX front-camera preview.
- ML Kit face detection; multiple faces are rejected for enrollment/matching.
- TensorFlow Lite face embeddings using Intel Open Model Zoo `face-reidentification-retail-0095` (128x128 RGB input, 256-dimensional output).
- Enrollment flow: member enters a name and explicitly consents, then five face samples are averaged into one embedding.
- Local Room database for member records.
- AES-GCM encryption of stored face embeddings using an Android Keystore key.
- Cosine-similarity matching against enrolled members, with an unknown-member fallback.
- Member list and per-member biometric deletion.
- Battery level and charging-state display.
- Material Design 3-based kiosk UI.

## Build requirements

The Gradle `preBuild` task downloads the pinned upstream `intel0095_float32.tflite` model from the `models-v2` release and bundles it into the APK. The app does not download the model or send biometric data over the network at runtime. A build machine therefore needs network access to GitHub for the first model download.

Run:

```bash
gradle assembleDebug
```

The APK is created at `app/build/outputs/apk/debug/app-debug.apk`.

## Enrollment and recognition

1. Grant camera permission.
2. Tap **ثبت عضو جدید**.
3. Enter the member's name and proceed only after they have given informed consent.
4. Keep one face in view until five samples have been collected.
5. The embedding is encrypted and stored locally. The original camera frame is not stored.
6. A returning face is compared with stored embeddings; low-scoring matches are shown as unknown.

The initial cosine threshold is 0.58. It is a starting point, not a validated operating threshold. Test false-accept and false-reject rates with consenting participants and adjust it before any operational use.

## Privacy, security and limitations

- Face embeddings are biometric personal data. Obtain explicit informed consent and provide a lawful alternative check-in method.
- Embeddings are encrypted at rest with Android Keystore AES-GCM. Removing the app or losing its Keystore key can make existing records unrecoverable.
- The current app stores no raw face photographs and has no server synchronization.
- **There is no liveness / anti-spoofing detection.** A photo or video may fool the current implementation. Do not connect this MVP directly to a door lock or use it as the sole security control.
- Face matching accuracy, camera crop alignment and threshold need real-device validation on the Galaxy A54 and Galaxy A7 (2018).
- The app can display battery state but cannot control the phone's charging circuit. Use Samsung's system Battery Protection for charge limits.

## Third-party model

See [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) for model attribution and license details.
