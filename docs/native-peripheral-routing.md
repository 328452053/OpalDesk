# Native peripheral routing

## Operation

**Session follow (1.0.46 beta)** is separate from the native pen/touch experiment.
Search DeX Settings for **Keyboard and mouse follow the workspace**. It is on by
default. Click the window you want to type in on a local or wired desktop; this
does not bind a keyboard to each individual app display. For a cast desktop,
open that session’s phone trackpad. For a single app, open the output preview on
the phone: left click and drag act as touch. Native right click and scroll are
not provided. Click a text field to let Android assign typing focus; if it
remains on the phone, use the receiver keyboard. The switch does not add a control channel
to plain mirroring or to an unauthorized receiver. Select **Host Screen** under
**Default Mouse Target** to keep input on the phone. Turning off session follow
does not reset manual targets, wired global binding or lab settings. If the engine stopped unexpectedly and the previous monitor is gone, OpalDesk leaves an unverifiable mouse association alone. Use the phone trackpad, or reconnect the old monitor and exit its desktop normally before switching to the new one.

When native mouse binding cannot be verified on a wired monitor, open the
phone trackpad. Move and click inside its pad to control the current wired
desktop (Presentation or Direct Extended). If forwarding is unavailable or
Android delivers the mouse elsewhere, use your finger on the pad instead.

**Native pen/touch routing:** In DeX settings,
search **Native Peripheral Routing (Beta)**, or open **Labs**, for the session-only switch. It is off by default and enabling it directly uses native routing with Android source
masks, without requiring specific vendor names, exclusive device capabilities or
absolute-axis combinations. Android remains responsible for hardware recognition.
There is no separate strict mode or compatibility switch.

Mouse and keyboard retain their existing owner. Other external physical interfaces
use the verified descriptor association lifecycle. When routing is enabled, pen and
touchscreen can choose the external physical display or the host/system route.
A composite descriptor is indivisible and follows the pen target when it reports
pen and touch capabilities. Host/system releases associations owned by the special
peripheral router; a system-created external association is not overwritten.
Existing external associations whose ownership cannot be verified are not seized.
Gamepads retain focused-window routing; virtual and built-in inputs are not taken over.

Settings reflect daemon acknowledgements. When the required system association or
verification APIs are missing, the global binding and Labs switches explain the
limitation rather than offering an action that cannot succeed. The regular mouse
target remains separate. When using a mouse on a wired display, try selecting
External DeX in the default mouse target, and check Peripheral Diagnostics for
device detection.

The diagnostics panel lists device names,
runtime IDs, source masks, observed display associations and managed binding state.
A foreign visible task on the physical screen is a possible conflict indicator,
not definitive detection of another surface replacing the display content. The
rescan action uses the existing display lifecycle, without forcing another app off
screen. Temporary host-input rescue suspends native peripheral associations.

## Move across displays (Beta)

Connect one wired monitor, keep both screens awake and select **System Native**.
Open **Labs → Wired desktop & input → Move across displays · Beta** in either
settings interface. Drag the external display into place or use the side and
alignment controls. The layout is saved, including staggered offsets.

- **Auto switch** is a third choice under **External Mouse / Keyboard Target**
  in the console and **Default Mouse Target** in DeX. It defaults to off and
  remembers the preference across connections. With one eligible USB or
  Bluetooth mouse, selection is automatic. With several, choose one in Labs.
  Reconnection checks eligibility again. Device IDs are never saved. Choose
  either manual target to end crossing.
- For a **temporary session**, leave a manual target selected and choose one
  mouse in Labs. In an OpalDesk window, pause at the green edge for 160 ms.
  Android determines the landing point. A system bar or another app can
  intercept the edge.

Auto switch first checks the existing per-descriptor mouse binding. If
verification fails, try a manual target or reconnect the mouse. Cast, high
precision, input rescue, global binding and additional monitors prevent
automatic crossing. A wheel mouse with X/Y motion and one normalized
auxiliary axis (GENERIC_1, range 0 to 1) may be eligible even when it
advertises a joystick source. The existing composite routing checks still
apply. If this mouse has no verified binding on the host, select the external
screen first, leave native peripheral routing off and confirm the mouse works
there before selecting Auto switch. Actual sticks, gamepads, alphabetic keyboards,
pens and touch interfaces remain excluded.

Global detection extends the gesture to the launcher and other apps. It
requires a 64-bit daemon, a supported system cursor position API, and read
access to a unique cursor-only event node. The daemon watches relative motion
and mouse button state without grabbing the device. If monitoring fails,
OpalDesk rechecks the binding before resuming window-local crossing.

With global detection active, push outward at the shared edge or pause there
for 160 ms. Release all mouse buttons first. On aligned unequal-resolution pairs
where one display spans the other along the seam, an outward push can cross
along the full facing edge (mapping onto the target seam), while passive dwell
and staggered layouts remain restricted to the shared seam minus corner margins.
Clicking, sliding along the edge, or touching an overhang resets pending edge
progress without requiring a 28 px pull-back before trying again. After a
crossing, move at least 28 pixels inward before returning. Native association
changes are polled at short intervals (15 ms, up to 320 ms) and the 300 ms
cooldown counts from submission.

Before changing the route, a virtual mouse can move the destination cursor
near the corresponding edge. Each attempt uses only relative X/Y reports,
with at most six corrections based on system readback (250 ms total budget,
retrying transient UHID backpressure and verifying the virtual device once per
crossing). After placement, queued events are drained and the switch is aborted
only if layout changed, a button is held, or the pointer moved at least 28 px
back inward. It never clicks or scrolls. If a correction fails to settle,
Android controls this landing and the next crossing can try again. If virtual
mouse creation or binding is denied, crossing continues without further setup
attempts in this session.

Binder TX 125 carries the desktop grant, display, selected mouse identity
and direction. TX 136 starts, stops and checks the monitor for the same
grant. Only start carries geometry. The helper checks status every 1.5
seconds. The monitor expires after six seconds without a valid heartbeat.
Neither transaction streams cursor samples, key events or screen content.

For hardware checks, test both directions on unequal resolutions, including
a staggered edge. Verify quick pushes and dwell, reversing during placement,
drag and corner rejection, sleep, reconnection and switching back to manual.
Check that clicks arrive once and that a second mouse, keyboard, touch and
stylus routes remain unchanged. Compare idle power with Auto switch off and on.

## Pen data

Local window forwarding carries orientation, tilt, distance, pressure and up to
16 historical MOVE samples per packet when Android supplies them. Historical
coordinates use the same cropped window mapping as current samples. When native
routing is enabled pen hover deduplicates same-timestamp events rather than
imposing the normal 16 ms interval. Finger and ordinary mouse packet formats
remain unchanged. The per-window virtual-display architecture still requires
coordinate mapping and event injection; native association to the physical
desktop is not direct per-app pen passthrough. UHID fallback and Compose-generated
hover may not expose all advanced pen axes.

Mixed finger/pen contact source stabilization is now a default window input
behavior, independent of the optional native peripheral association switch.
Contact identity is maintained from DOWN through UP/CANCEL even when a pen
joins a finger gesture or vice versa. Ordinary mouse events bypass this state
tracking; existing passive hover and scroll policies are retained.
The former pen/finger compatibility preference is no longer consulted.
Verify pen-first and finger-first gestures on built-in touchscreens as well as
external tablets before promoting this change to a release.

## Hardware acceptance checklist (manual)

1. Baseline with native peripheral routing off: USB/Bluetooth mouse, keyboard, scroll,
   IME, multi-window focus, drag, trackpad, disconnect/reconnect.
2. USB touch monitor and pen display: identify source capabilities in diagnostics;
   switch each independently where descriptors differ, then switch a composite
   interface and confirm it follows one target.
3. WPS PDF annotation, a note-taking app and a drawing app: distinguish finger
   and pen, hover, pressure, tilt, eraser, fast strokes and palm rejection where
   Android/app supports them.
4. Test corners and center at 0/90/180/270 degrees, display scaling, overscan,
   different resolutions, fullscreen and resized windows; verify pen alignment.
5. Open a second display application: inspect visible-task hint, stop the other
   application, rescan and verify recovery. Exercise temporary host-input rescue,
   expiry, engine restart and display unplug while holding an input.
6. Compare frame pacing and stroke responsiveness with the default route.

Hardware acceptance requires the actual peripherals and target apps; JVM tests
and APK assembly do not establish their physical behavior.

## Ending experimental mouse crossing

If the original binding is refused during cleanup, the experimental association
is released. At most two retries can restore the previously selected manual
target, and only if Android confirms the same mouse is unassigned and the same
wired renderer and monitor still own the route. New target selections, renderer
handoffs, device loss and native-routing ownership invalidate the recovery.
This does not retry normal mouse binding or change its defaults.

## Retesting a wired mouse that remains on the phone

**Move across displays · Beta** lives under **Labs → Wired desktop & input** in both
DeX Settings and phone console settings. Use the temporary session to test one
mouse independently of **Auto switch**. **Default Mouse Target** and
**System Native** are still under Input & Keyboard → Mouse & trackpad in DeX Settings.
**Native Peripheral Routing** and **Global Peripheral Binding** are separate controls.

1. Keep both displays awake. Keep the same wired monitor and USB or Bluetooth mouse for
   both attempts. Find **Default Mouse Target** and select **External DeX**. That leaves
   experimental crossing. Note whether the pointer moves on the monitor.
2. If step 1 works, select **System Native**, then choose the mouse under **Labs → Wired
   desktop & input → Move across displays · Beta**. Keep other routing options unchanged.
   In an OpalDesk window, move to the green edge and pause. Note which screen the pointer ends up on.
3. Report both results and their local times with **Include logs** selected while the
   mouse and monitor are still connected. If prompted after updating, reactivate the
   bundled engine first. Mention if the mouse is absent under **Peripheral Diagnostics**.

The report records existing routing outcomes, the selection and a fresh association
readback for up to six physical input devices (pointer devices first). The new fields
use connection-local Android IDs, source masks and display IDs, not names, descriptors,
serials or coordinates. An accepted association call does not prove the mouse is working.
`associated=?` means readback is unavailable; a negative value means Android did not
report an associated display. `recordedTarget` is the legacy router's record, not an
actual system readback. A refused request does not by itself identify an OS permission
problem. Identical observations are deduplicated. Routing and experiment defaults are unchanged.
