# Task 7 dependency validation

- MediaPipe: `com.google.mediapipe:tasks-vision:0.10.32`
- Resolution check: `./gradlew :app:dependencies --configuration debugRuntimeClasspath` resolved exactly `0.10.32` successfully.
- Model source: https://storage.googleapis.com/mediapipe-models/pose_landmarker/pose_landmarker_lite/float16/1/pose_landmarker_lite.task
- Model variant: `pose_landmarker_lite`, float16, version 1
- Model asset: `app/src/main/assets/pose_landmarker_lite.task`
- Model size: 5,777,746 bytes
- Model SHA-256: `59929e1d1ee95287735ddd833b19cf4ac46d29bc7afddbbf6753c459690d574a`

Runtime model accuracy, decoder frame counts against a real recording, and on-device resource behavior are unverified because no device or real sample was available.
