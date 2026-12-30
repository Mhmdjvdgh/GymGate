# GymGate

Android-native gym entrance kiosk with on-device face detection and recognition.

## MVP

- Full-screen kiosk experience
- Front camera preview and face detection
- Member enrollment and on-device face embeddings
- Returning-member matching with conservative unknown fallback
- Battery percentage and charging-state display

## Planned stack

- Kotlin + Android
- CameraX
- ML Kit Face Detection
- TensorFlow Lite face-embedding model (to be integrated after model licensing and compatibility review)
- Room local database
- GitHub Actions APK builds

## Privacy and safety

Biometric enrollment must require informed member consent. Store only the minimum biometric data needed, protect it at rest, provide deletion, and do not treat face detection alone as identity verification.

## Current scope

No physical gate/lock control, server synchronization, attendance billing, or liveness guarantee in the initial MVP. These are later milestones.
