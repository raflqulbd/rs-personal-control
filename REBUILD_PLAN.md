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

Planning and clean implementation branch created. No new APK is claimed ready until the new Android build passes checks and is tested on the target phone.
