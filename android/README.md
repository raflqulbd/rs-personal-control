# RS Companion (Android)

Native Android companion for the user's Samsung Galaxy A01 (Android 12 / One UI Core 4.1).

## Implemented in the current branch
- Persistent pairing identity and 12-character pairing code through the existing Supabase signaling endpoint.
- Explicit camera request shown on Samsung; the Samsung user must tap the start button.
- Camera capture and WebRTC video signaling in a dedicated foreground service.
- Ongoing notification with a Stop action; the iPhone dashboard also sends a remote stop signal.
- Camera permission checks and service cleanup; service is non-sticky and will not silently restart camera after process death.
- GitHub Actions debug APK build.

## Still requires validation
- Install and runtime tests on the actual Galaxy A01 / Android 12.
- Confirm camera continues during app switching and screen-off on Samsung One UI.
- Confirm notification Stop, iPhone Stop, permission revocation, network loss/recovery.
- Verify the deployed Supabase Edge Function configuration and live end-to-end signaling.

A successful CI build confirms compilation and APK packaging only. It does not prove background-camera behavior on the target phone. No camera access is allowed without visible Samsung-side consent.
