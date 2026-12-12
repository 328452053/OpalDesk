# CarPlay sender — mCarPlay reuse (not an installable plugin)

**Current source layout and verification: [MIGRATION.md](MIGRATION.md).** This supersedes the original Phase 0 plan below. The previous standalone probes were removed. Full upstream session/media sources are imported but pending integration; do not enable the plugin yet.

Goal: Android to an original wireless CarPlay head unit; no separate receiver APK. This directory is isolated research, not registered with the official plugin runtime, and is excluded from shipping artifacts. Do not advertise vehicle compatibility until measured.

## Reference audit (2026-12-12)

| Reference | Pinned HEAD | Initial license / scope |
| --- | --- | --- |
| [CarDeck](https://github.com/shaonialife/cardeck/tree/38a3f2f438d7e48272d3cf42fcecda725f98c5bf) | `38a3f2f438d7e48272d3cf42fcecda725f98c5bf` | MIT root license verified; Android sender; individual source provenance still pending. |
| [Slipstream](https://github.com/cfraz89/slipstream/tree/052800f37b119dc7d2ef8c57dde092f4a74ec5f9) | `052800f37b119dc7d2ef8c57dde092f4a74ec5f9` | Core MIT/Apache-2.0 per README; Android APK AGPL-3.0; audit module boundaries before reuse. |
| [HyperCar](https://github.com/fw867/hypercar/tree/9eafa22973fb6fcdc77be1de84ff5ae6adb02685) | `9eafa22973fb6fcdc77be1de84ff5ae6adb02685` | GPL-3.0 root license verified; compatibility research only. |
| [DiPlay](https://github.com/shihabal3amri/DiPlay/tree/bf1238ee49dde1f23dd0b8ced1f46893107095f8) | `bf1238ee49dde1f23dd0b8ced1f46893107095f8` | Receiver, not sender; mixed copyleft and experimental accessory identity, not approved as a distributable test dependency. |

CarDeck reports an Audi MIB3 video/touch demonstration, not an independently verified OpalDesk result. Its published test workflow skips accessory verification. DiPlay reports an extracted accessory identity. Neither establishes an acceptable authentication path for OpalDesk. Do not import identity assets, weaken trust checks, or embed reference APKs. CarDeck's declared Android dependencies include AndroidX and Shizuku; UI and privilege management are not candidates for wholesale reuse. File-level origin and transitive dependency checks remain mandatory before code import. No upstream implementation is copied in this phase.

## Go / no-go

1. Verify an authorized peer and documented trust mechanism, including invalid-peer rejection. No production transport until this gate passes.
2. Verify discovery, connection and bounded media negotiation on an authorized test bench, then an original head unit while parked. Record actual device/firmware and audio/input results.
3. Check source provenance, license notices and dependencies for every imported file. Keep GPL/AGPL implementation out of the MIT host.
4. Only after gates 1–3, register `carplay` using `plugins/REGISTRATION.md`. Reuse existing session leases, encoder, input and audio facilities. Keep Android permission prompts and network ownership in the appropriate host component; no new global window manager.
5. Default to restricted driving UI; without trustworthy parked state, no general desktop or video playback. Preserve original head-unit navigation and controls. Fail closed on authentication and resource conflicts.

## Verification

Run `bash scripts/verify-android.sh :bridge:test :helper:testDebugUnitTest :helper:assembleDebug` from the project root. The selected vendor modules and retained security adapter are JVM-test-only, not a vehicle compatibility claim.

## Status

Initial reference pins and root-license review complete. At the start of this audit the Mac mini ADB tablet was offline; no original vehicle was available for testing. Full file-level audit, authorized authentication, hardware negotiation, audio and input remain open. Do not publish a plugin or register a functional catalog entry based on this probe.
