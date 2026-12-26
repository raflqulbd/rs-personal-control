# RS Companion (Android)

Initial native Android companion scaffold for the user's own Samsung Galaxy A01 (Android 12 / One UI Core 4.1).

## Current milestone
- Native Android app project.
- Runtime permission prompts for camera, microphone, and location.
- Clear on-screen permission state.
- GitHub Actions builds a debug APK artifact.

## Not implemented yet
- Authenticated iPhone-to-Samsung pairing.
- WebRTC camera/audio transport.
- User-approved screen sharing via Android MediaProjection.
- Any remote device-control feature.

No credentials or service-role keys belong in this repository. Remote access must use authenticated, short-lived pairing, encrypted transport, explicit Samsung-side consent, and a persistent visible Android foreground-service notification while camera/audio capture is active.
