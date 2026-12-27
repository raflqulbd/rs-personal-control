# RS Personal Control — Clean Rebuild

This branch is the clean rebuild workspace. The existing `main` branch is intentionally left untouched as a fallback.

## Product layout

- **iPhone controller:** RS Personal Control. Shows pairing state, explicit connection requests, and approved live camera/audio sessions.
- **Android companion:** RS Companion for Samsung Galaxy A01 (Android 12). Owns all Android camera, microphone, and location permissions and shows a persistent, visible session state.

## Non-negotiable safety and reliability rules

1. No camera, microphone, or location access without a visible, user-initiated approval on the Samsung device.
2. The iPhone cannot silently grant Android permissions.
3. Pairing identity is persisted securely and is not regenerated on every app launch.
4. Connection/session state is separate from pairing identity; app restart must not silently create a new pairing.
5. Camera/audio startup is staged and errors are surfaced in the UI; no silent crash loops.
6. Stop/revoke controls are always available on the Samsung companion.
7. Network transport must use authenticated, encrypted sessions; do not expose raw camera streams publicly.

## Build sequence

1. Define the pairing and consent state machine.
2. Build and test the Android companion independently (permissions, lifecycle, foreground session, camera preview).
3. Build the iPhone controller and pairing flow.
4. Add authenticated WebRTC media transport.
5. Test install, restart, reconnect, permission denial/revocation, backgrounding, and network changes on real devices.

## Current target device

- Samsung Galaxy A01
- Android 12 / One UI Core 4.1

## Status

Android camera session has been moved into a dedicated foreground service on clean-rebuild. The Samsung user must approve the camera request in the visible app; an ongoing notification provides a Stop action. Camera capture, WebRTC peer, signaling polling, and a partial CPU wake lock are owned by the service so Activity destruction does not directly release the stream. Android camera foreground-service and notification permissions are declared. The service is intentionally not sticky: after process death or reboot it does not silently restart camera capture.

The iPhone controller is currently a web app/PWA in index.html (not a native iOS app). The deployed Supabase Edge Function is external to this repository and must be verified separately. Real-device validation is still required on the Galaxy A01 for app switching, screen-off streaming, both Stop controls, permission revocation, and reconnect behavior. Do not treat a successful CI build as proof that the OEM allows screen-off camera capture.
