# Third-party model notices

GymGate uses `intel0095_float32.tflite`, a converted form of Intel Open Model Zoo's `face-reidentification-retail-0095` face embedding model.

- Model publisher: Intel Corporation.
- Model weights license: Apache License 2.0.
- Input: 128 x 128 RGB pixels normalized to [-1, 1].
- Output: 256-dimensional face embedding.
- The model is downloaded at build time from the upstream hugocornellier/face_detection_tflite models-v2 release and bundled into the APK. The app does not download biometric model files at runtime.

Apache License 2.0: https://www.apache.org/licenses/LICENSE-2.0
Model documentation and attribution: https://github.com/hugocornellier/face_detection_tflite

Biometric embeddings are personal data. GymGate stores embeddings locally, encrypted with an Android Keystore AES-GCM key. It does not store original camera frames. Enrollment must only be performed after explicit informed consent. This initial implementation has no liveness detection and must not be treated as secure anti-spoofing or sole access control.
