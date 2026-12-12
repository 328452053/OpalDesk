# Host integration — experimental media adapter

## Current implementation

`bridge/.../plugin/sdk/carplay/CarPlayMediaEndpoint.java` defines the Java 11 compatible shared media capability. `bridge/.../stream/CarPlayHostMedia.java` implements it with existing `GameStreamDesktopResources`, `RemoteStreamSink.FrameListener`, `AudioStreamCapturer.forPcm` and `GameStreamDesktopResources.injectMotion`. `CarPlayTouchState` turns a two-slot contact snapshot into native DOWN/POINTER_DOWN/MOVE/POINTER_UP/UP/CANCEL edges. It does not duplicate the host's input injection or display ownership. No new global owner is added. The adapter is package-private, requires a pre-reserved host resource and a host-controlled authorization policy, and is not currently constructed by a production entry point. The existing resource still launches the Moonlight desktop renderer; only a future authorized lab coordinator/restricted presentation may activate it. Do not enable the general DeX presentation in a vehicle.

`plugins/carplay/src/.../protocol/CarPlayHostBinding.kt` connects the actual verified media session to the shared endpoint: negotiate geometry, prepare host, activate network media, then start host delivery and request IDR; attach separate CSD to keyframes; copy borrowed buffers before return; route PCM at the host's actual 48 kHz stereo format; decode strictly descriptor-bound HID contact snapshots; close via the host lifecycle worker. Audio requires a nonempty host-approved UID list and the existing PCM split policy, with no all-device fallback. No second encoder or audio recorder implementation. The physical Android input/capture/display methods are compiled but not exercised on hardware. Media binding remains in Helper test sources, not a registered plugin. The shared host adapter is included in the daemon build but has no active runtime caller; do not claim a zero-byte host delta. The adapter's owner must provide a live non-inline cleanup executor and a continuously valid host authorization/screen policy. An actual event channel, trusted descriptor registration, parked/restricted presentation, lifecycle coordinator and shutdown integration are still required.

`AirPlayVideoSessionTest.hostEndpointCallbacksFeedActualEncryptedMedia` uses a simulated host capability to drive the real authenticated TCP/UDP session; verifies separate CSD + pooled length-bounded IDR and borrowed PCM copied before producer buffer reuse. `CarPlayTouchStateTest` verifies native edge sequences and host profile limits. `CarPlayHidContactsTest` verifies physical-range normalization, exact report lengths and two-slot IDs. These tests do not establish a real vehicle connection or Android injection results.

The earlier design notes below are historical context; the adapter above supersedes the claim that there is no host source yet.

Final host-adapter checkpoint: Mac mini `:bridge:test :helper:testDebugUnitTest :helper:assembleDebug` succeeded. Helper: 809 tests, zero failures/errors/skips, including 187 CarPlay/mCarPlay tests. Bridge: 570 reported tests, 564 passed, 6 skipped, zero failures/errors, including four new CarPlay touch/profile tests. Thus 191 CarPlay-specific tests passed across both suites. `git diff --check` exited 0; the Android ADB tablet is still offline. First compile rejected Java records because Bridge targets Java 11; replaced records with compatible value classes and reran successfully. No plugin artifact, install, commit, push, or release. No changes to existing Moonlight/OpalCast encoder, audio or input implementations; the new host adapter is not activated by them.

This is a design and regression-test checkpoint, not a registered or usable CarPlay plugin. Authentication and dependency provenance gates in SOURCE-AUDIT.md remain mandatory.

## Existing host seams verified on OpalDesk 48264884

| Concern | Existing owner / entry point | Future CarPlay integration |
| --- | --- | --- |
| Exclusive desktop admission | `DesktopOwnership.reserveMoonlight`, `reserveRemote`, `reservePhysicalLaunch` | Generalize the existing exclusive external-projection slot with an explicit protocol owner; preserve current Moonlight wrappers. Do not expose the slot to arbitrary unauthenticated plugin calls. |
| Transport admission | `RemoteSessionRegistry.acquireGameStreamLease`, `RemoteStreamServer.acquireGameStreamLease` | Same exclusion slot for a verified external projection; hold it while setup or cleanup is outstanding. |
| Admission orchestration | `OpalCastCompositorBridge.reserveGameStreamDesktop` | Reserve desktop first, transport second; on failure roll back in reverse order. Extract only after a real protocol adapter is available. |
| Display readiness | `DesktopOwnership.expectMoonlightDisplay`, `awaitRendererReady`, `beginDirectRemoteInput` | Bind the expected display and generation to the verified external session; no primary-display input. |
| Media / input cleanup | `GameStreamDesktopResources.close`, `PerDisplayInputRouter` | Reuse the underlying sink, input and resource cleanup. Do not reuse Moonlight-specific stream configuration as a CarPlay wire contract. |
| Local lifecycle | `GameStreamSessionGate` | Reuse or lift this protocol-neutral gate; no second desktop ownership manager. |

The existing host excludes even companion/catalog transports when the exclusive transport lease is active. Retain that conservative behavior for initial CarPlay rather than changing OpalCast concurrency semantics. A later relaxation would require separate performance and ownership tests.

## Proposed SDK semantics

- Host authenticates the peer and authorizes a restricted driving presentation before admitting a session. The protocol module cannot grant its own trust or desktop lease.
- The host grants an opaque session capability tied to an actual display and generation. Plugin receives encoded media through bounded consumers and can request a keyframe; it never owns global encoder or display pools.
- Input callbacks carry the session capability and native event data; host checks generation, current display, renderer readiness and safety policy at dispatch. Cancel held touches/keys on disconnect; never route invalid coordinates or old callbacks to a replacement display.
- Disconnect revokes input first, then drains transport/media and closes surfaces, then releases the two host reservations. On cleanup failure, retain admission exclusion until the host can confirm recovery; do not grant another session onto live resources.
- Helper owns Android Bluetooth/Wi-Fi consent and selected network lifetime. Daemon uses explicit per-session network/transport bindings; no process-wide route changes or secret-bearing diagnostic events.

## Regression coverage

`bridge/test/io/github/lengsukq/opaldesk/daemon/stream/ExternalProjectionAdmissionTest.java` exercises the actual existing desktop, transport and input-gate primitives: active desktop exclusion, second-reservation failure rollback, stale cleanup, input revocation while resources remain leased. These tests establish existing host assumptions only; they do not implement CarPlay or prove future adapter correctness. Run with `bash scripts/verify-android.sh :bridge:test` on the normal build host.

No production source, plugin catalog, signing format, runtime entry, network listener or main APK payload is changed by this checkpoint.

## Verification (2026-12-12)

- Mac mini: `bash scripts/verify-android.sh :bridge:test` completed successfully with the existing external JDK/Gradle toolchain. The JUnit XML for `ExternalProjectionAdmissionTest` confirms 4 tests, 0 skipped, 0 failures, 0 errors. This invocation did not assemble an APK.
- Recompiled both offline probes from byte-identical sources in a separate JDK 21 environment with `--release 17`; all 21 checks passed again.
- The root CatPlay Cargo workspace manifest has no workspace license declaration. No dependency or binary has been added; a compatible grant and authorized real-peer handshake remain open.
