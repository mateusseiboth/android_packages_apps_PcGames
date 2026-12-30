# Games (PcGames)

The game hub, the instant replay and the performance overlay of LineageOS for PCs. The hub is one full-screen place
for the PC's games, made for a controller: the Android games and the Linux games of the containers, with their art.
The instant replay keeps the last minutes of the screen and of the sound encoded in memory, and saves them to a
video file without stopping the game.

## The hub

`HubActivity` opens from its launcher icon. It takes `org.lineageos.pcgames.action.OPEN_HUB` for the
controller's Home button, which the system sends once that shortcut exists (see "Not done yet").

What it lists (`GameSources`, `core/Game.kt`):

- Android games: the launcher apps whose `ApplicationInfo.category` is `CATEGORY_GAME` (or that still set the old
  `FLAG_IS_GAME`), and every app the key mapper has a profile for, since many games never set the category. The
  key mapper gives those through `ProfilesProvider` (`content://org.lineageos.pckeymapper.profiles/packages`,
  signature permission `org.lineageos.pckeymapper.permission.READ_PROFILES`).
- Linux games: the launcher entries of the containers whose desktop file has the `Game` category, Steam itself
  included, from PcWayland's catalog through `LinuxGamesProvider` (`content://org.lineageos.pcwayland.games/games`
  and `/icon/<id>`, permission `ACCESS_SHORTCUTS`).

A missing source (the key mapper or the compositor not installed or not answering) adds nothing; the hub shows
what the others give. The list is read again each time the hub comes to the front.

The screen: the focused game's name, source and button hints at the top, over its own art blurred and darkened
(`Modifier.blur`, a GPU `RenderEffect`), which fades to the next game's as the focus moves. Below, one shelf per
source, each sorted by name. A card is the app's banner when it ships one (Android TV banners), else a cover
made from its icon: the icon's most common saturated hue, darkened for the card and lighter for a glow behind
the icon (`core/CoverColors.kt`). Grey icons get a hue from the game's name. Only what is on the PC is shown:
no art is downloaded.

Controls: the D-pad or the left stick moves the focus (Android turns the stick into D-pad keys), A opens the
game, X opens its options, Y opens the search, B closes what is open and then leaves the hub. `HubActivity` turns
the controller's A into the confirm key and sends B to the back dispatcher itself, so the same code serves the
controller, the keyboard, the mouse and touch. The search filters the shelves while typing, by any part of the
name, ignoring case and accents (`GameLibrary.normalize`).

Options (`GameActions`): play, key mapper (Android games), app info and uninstall. Android games go through the
package manager and Settings; Linux games through PcWayland's activities for launchers (`LaunchAction`,
`LinuxAppInfoActivity`, `UninstallActivity`), with the game's shortcut id in `EXTRA_SHORTCUT` and the hub's
display in `EXTRA_DISPLAY`, so the game's window opens where the hub is.

The design is our own: a dark screen made to be read from a distance, a warm accent for the focus and a teal
one for state. It does not follow any other console or desktop interface.

## The instant replay

Off by default; the person turns it on in the hub's replay page (the chip at the top right). It then runs as
`ReplayService`, a foreground service of type `mediaProjection` with its notification (save, turn off) for as
long as it records, and starts again after a restart (`ReplayBootReceiver`, on `USER_UNLOCKED`) while it stays
on.

Settings, kept for the next start (`ReplayState`, `core/ReplayPlan.kt`); changing one while it records starts
the recording over, and the page says so:

- Resolution: Screen (the display's own size), 1440p, 1080p, 900p, 720p, 540p or 480p, by the short side of the
  picture and in the display's shape (1080p is 1728 x 1080 on a 2560 x 1600 screen). The page offers the
  display's size and the resolutions below it; a saved one as large as the display or larger records at the
  display's size. The default is 1080p, which is the display's size on smaller screens. The bitrate follows
  the area: 12 Mbit/s at 1080p, never under 2 Mbit/s.
- Software encoder: "Only the graphics card's encoder" (the default) or "Use the processor when the GPU has no
  video encoder". See below.
- Length: 30 seconds, 1, 2 or 5 minutes, or a length typed as minutes and seconds (`1:30`) or minutes
  (`1,5` or `1.5`), at least 15 seconds; 1 minute by default. The most it keeps is what fits in a quarter of the
  memory free when it starts, at the chosen resolution's bitrate with room for overshoot, in steps of 5 seconds:
  about 4 minutes at 1080p with 2 GB free. A length over that becomes that, and the page shows it.

How it records:

- Video (`ScreenEncoder`): a `VirtualDisplay` with `VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR` (allowed by
  `CAPTURE_VIDEO_OUTPUT`, so there is no MediaProjection prompt) mirrors the default display into the input
  surface of `c2.pc.avc.encoder`, the GPU's H.264 encoder, so the frames go from the compositor to the encoder
  as GPU buffers. Both have the chosen resolution's size; 60 frames per second; a key frame every 2 seconds, and a repeated frame after 100 ms of a still
  screen so the key frames keep coming. Windows of Linux apps are Android windows, so they are in the mirror.
  Content that protects itself (`FLAG_SECURE`, DRM video) comes out black, as in any recording. A new resolution
  or a rotation starts the recording over at the new size.
- Without the GPU's encoder (`persist.vendor.pc.hwvideo 0`, a GPU without one such as nouveau, or one that does
  not start) the replay records only when the person turns on the software encoder on the replay page (off by
  default, kept in `ReplayState`). Then it uses the platform's H.264 encoder on the processor,
  `c2.android.avc.encoder` (found by name in `MediaCodecList`; any other software-only H.264 encoder of the
  system if that one is missing), through the same mirror, buffer and saving: at most 1280 x 720 in the
  display's shape (the `VirtualDisplay` gets the smaller size and the compositor scales the mirror into it),
  30 frames per second, 9 Mbit/s at 1080p in proportion to the pixels (4 Mbit/s at 720p). The GPU's encoder
  always goes first. With the option off the replay does not start: it turns itself off and says in a
  notification that the option exists. The software encoder at 60 frames per second and full size would take
  a core from the game, which is why it is opt-in and capped (`ReplayEncoder` in `core/ReplayPlan.kt`).
- Sound (`SystemAudioEncoder`): what the PC plays, in AAC at 48 kHz stereo, 160 kbit/s. It is the capture
  `AudioPlaybackCaptureConfiguration` makes: a loop back mix of the media, game and unknown usages, so the sound
  still plays. That class needs a MediaProjection; this app registers the same mix as an audio policy of its own
  (`MODIFY_AUDIO_ROUTING`) and reads it with `CAPTURE_AUDIO_OUTPUT`. Calls are never captured, and apps that
  refuse playback capture stay out. When the policy is refused the replay keeps the video only.
- The buffer (`core/ReplayBuffer.kt`): the encoded frames and audio blocks in memory, cut at key frames only, so
  it always starts with one and holds a little more than the chosen length, never less. A cap of 1.5 times the
  target bitrate over the length cuts sooner when the encoder overshoots. 1 minute at 1080p is about 90 MB.
- Saving (`ReplaySaver`): `MediaMuxer` copies the buffer into an MP4 in `Movies/Replays`, named
  `Replay <date> <time>.mp4`, without encoding again; it takes well under a second and the game goes on. The file
  stays pending (hidden from galleries) until it is complete, and the notification then opens it.

Saving: from the replay page, from the notification, and from the system's shortcuts through
`ReplayCommandReceiver` (`org.lineageos.pcgames.action.SAVE_REPLAY`, signature permission
`org.lineageos.pcgames.permission.CONTROL_REPLAY`).

## The performance overlay

Off by default; the person turns it on in the hub's overlay page (the "Overlay" chip at the top right), or with the
system's shortcut (see "The shortcut" below). It then runs as `HudService`, a foreground service (type `specialUse`)
with a quiet notification that has a button to turn it off, and starts again after a restart (`HudBootReceiver`, on
`USER_UNLOCKED`) while it stays on.

### Formats

Four formats (`HudFormat` in `core/HudPlan.kt`), each with its own look (`HudPresets`), drawn by `hud/HudView.kt`:

- FPS only: the frame rate in large type with its label; the frame time and the 1% low next to it when turned on.
- Compact: one horizontal line, a group per measure (label, then values) split by thin lines, and a small frame time
  graph at the end. By default GPU use and temperature, CPU use and temperature, video memory, memory, FPS and frame
  time.
- Full (the default): a block with a column of labels and four columns of values, right aligned. GPU use, clock,
  temperature and power with a load graph; CPU use, clock and temperature with a load graph; one bar per processor
  core; video memory and memory, used of total; the fastest fan; FPS, frame time and 1% low; and the frame time graph
  with its min, avg and max.
- Classic: the block of the tuning tools: no box, outlined text, a color per measure, small units, use and
  temperature before the clock, and the frame time graph in a dark strip of its own with "Frametime" and the max.

A format sets the measures, their order, their values, the graph, the colors and the background. The person can change
any of them; the page then says the look is custom, and choosing the format again brings its own look back.

### Settings (`HudState`, kept for the next start; a change applies at once while it runs)

- Format, as above.
- Measures: each one on or off, moved up or down, and its values (FPS: rate, frame time, 1% low; GPU and CPU: use,
  clock speed, temperature, GPU power; video memory: total, shared memory (GTT); memory: total; battery: draw,
  charge; network: download, upload). Processor cores, fan and clock have no values to choose. The per core bars need
  the block (Full, Classic).
- Frame time graph: line, histogram (one bar per frame, red over 33.3 ms) or none; load graphs next to CPU and GPU
  (block only). The graph's scale is 0 to 40 ms with dotted guides at 16.7 ms (60 FPS) and 33.3 ms (30 FPS).
- Position: the four corners or the top center of the game's own window: a windowed game on the desktop has it in its
  window, a full-screen game on the screen (`HudPlacement`). It follows a window that moves at the next reading.
- Size: 75%, 100% or 150%. The earlier small, medium and large text map to these.
- Background: none (the text gets a shadow, or an outline in Classic), 35%, 60%, 70%, 85% or 100%.
- Colors: Tide, Ember, Classic (a color per measure) or Mono; and the frame rate in green (60 and over), yellow (30
  and over) or red.
- Show over: Games (the default: the Android games the hub lists, by category or key mapper profile) or Every app.
  Windows of Linux games belong to the compositor's app and cannot be told apart from other Linux windows yet, so
  Linux games need Every app. It never shows over the home screen, recents, the hub or the lock screen.
- Graphics card: the one that runs the game (the default), all of them (GPU1, GPU2... one row each), or one card by
  name and DRM folder (`HudGpuPicker`, #722). "The one that runs the game" is the card of the render node
  `pc-gpu-power.sh` publishes in `vendor.pc.gpu.render_node` (the GPU minigbm allocates every app's buffers on), found
  by comparing the sysfs devices of `/sys/class/drm/renderD*` and `cardN`; without that property, NVIDIA, else the card
  with the most video memory (a Radeon over the Ryzen's own), else the last card.
- Update every 250 ms, 500 ms (the default), 1 s or 2 s.
- Temperature in °C or °F.
- Reset all settings (the overlay stays on or off).

The page shows a live preview over a stand-in scene, with this PC's numbers; the hub's own frames stand in for the
game's frame rate and frame times.

### Where the numbers come from

- FPS: the frame rate SurfaceFlinger counts for the game's task, from WindowManager's task FPS callback
  (`registerTaskFpsCallback`, permission `ACCESS_FPS_COUNTER`). It covers the game's whole window tree, SurfaceView
  included. After 2 seconds without a report (a paused game, a loading screen) the overlay shows 0.
- Frame time, 1% low, min/avg/max and the graph (`hud/FrameTimeSource.kt`, `core/HudFrameTimes.kt`):
  SurfaceFlinger's frame statistics of the game's layer, the same as `dumpsys SurfaceFlinger --latency <layer>`,
  through SurfaceFlinger's binder dump (permission `DUMP`). The layer comes from `--list`: the app's SurfaceView
  buffers (`SurfaceView[<package>/<activity>](BLAST)#n`, where GameActivity, Unity and Unreal draw) first, then its
  windows' buffers (`<package>/<activity>#n`, NativeActivity), the one that presented the most frames; it is looked
  for again when it stops presenting. The statistics cover the last 64 display frames, so they are read four times a
  second, and only while a frame time or the graph is shown: each reading is a little work on SurfaceFlinger's main
  thread. The frame time is the average of the last 120 frames; the 1% low is the frame rate of the slowest 1% of the
  last 1000 frames (about ten seconds). Limits: the times are when frames reached the screen, so a frame the
  compositor dropped counts as a longer one; a Linux game counts as the compositor's busiest window; `FrameMetrics`
  only gives an app's own frames and `gfxinfo` only HWUI, so neither can be used. Without the permission the frame
  time falls back to the frame rate's period and the 1% low and graph are left out.
- CPU: the load of the whole machine from `/proc/stat` (Task Manager's `CpuTimes`/`CpuUsage`) and of each processor
  from its `cpuN` line (`CoreLoads`); the clock of the fastest processor from cpufreq's `scaling_cur_freq`, else the
  "cpu MHz" lines of `/proc/cpuinfo` (Task Manager's `CpuSpeeds`) (`CpuClockReader`); the package temperature from the
  CPU's hwmon driver by name (`coretemp` "Package id 0", `k10temp` and `zenpower` "Tdie" or "Tctl"), else the
  `x86_pkg_temp` thermal zone (`CpuTemperatureReader`). The processor's power (RAPL) is not shown: its files are root
  only since the PLATYPUS side channel, and the app has no root helper.
- GPU, per card: use, temperature, video memory (VRAM) and shared memory (GTT) from Task Manager's `GpuReader`
  (amdgpu `gpu_busy_percent` and `mem_info_*`, i915 and xe from their idle counters, the card's hwmon `temp1_input`);
  the clock from amdgpu's `pp_dpm_sclk` (the level marked `*`), i915's `gt_act_freq_mhz` or xe's
  `tile0/gt0/freq0/act_freq` (`GpuClockReader`); the power from the card's hwmon `power1_average` or `power1_input`
  (amdgpu, nouveau) or the `energy1_input` counter (discrete Intel) (`GpuPowerReader`); the name from amdgpu's
  `product_name` when the card has one. nouveau has no load and no clock; Intel has no video memory files. On an AMD
  APU the power is the whole chip's.
- Memory: used and total (`ActivityManager.MemoryInfo`).
- Battery: the draw while on battery (current times voltage from the health service, `BatteryManager`) and the charge.
- Fan: the fastest of every hwmon `fanN_input` (desktop boards, laptop firmware drivers, a graphics card's own),
  looked for once (`FanReader`); many laptops have none.
- Network: download and upload over the interfaces Task Manager counts (`NetDev`, `/proc/net/dev`).
- Clock: the time, in the system's 12 or 24 hour format.

A measure the PC does not give is left out rather than shown as 0. The loads need two readings, so the first one after
the overlay appears has none.

How it is drawn: a `TYPE_SECURE_SYSTEM_OVERLAY` window (`INTERNAL_SYSTEM_WINDOW`, granted by the platform signature)
marked as a trusted overlay, not focusable and not touchable, on the display of the focused task
(`createWindowContext`), wrapping a `HudView` that measures itself for its format. Being trusted, touches go through it
to the game without the untrusted overlay block, and games that hide other apps' overlays
(`HIDE_NON_SYSTEM_OVERLAY_WINDOWS`) do not hide it. The focused task comes from
`ActivityTaskManager.getFocusedRootTaskInfo` and a `TaskStackListener` (`MANAGE_ACTIVITY_TASKS`); the lock screen from
`KeyguardManager.addKeyguardLockedStateListener` (`SUBSCRIBE_TO_KEYGUARD_LOCKED_STATE`). It is a system window, so the
instant replay records it too.

### The shortcut

Shift+F12 turns the overlay on and off, once frameworks/base has its key gesture. The app's side is
`HudCommandReceiver`: the broadcast `org.lineageos.pcgames.action.TOGGLE_HUD`, explicit to
`org.lineageos.pcgames/.hud.HudCommandReceiver`, behind the signature permission
`org.lineageos.pcgames.permission.CONTROL_HUD`, which this app also holds (the system sends it as the receiver's
required permission). The page shows the shortcut only when `KeyGestureEvent` has
`KEY_GESTURE_TYPE_PC_TOGGLE_PERFORMANCE_OVERLAY`. What frameworks/base adds, as for `OPEN_HUB` and `SAVE_REPLAY`:

- `KeyGestureEvent`: `KEY_GESTURE_TYPE_PC_TOGGLE_PERFORMANCE_OVERLAY = 1009`, in the `KeyGestureType` IntDef and in
  `keyGestureTypeToString`.
- `InputGestureManager`: a system shortcut `createKeyGesture(KeyEvent.KEYCODE_F12, KeyEvent.META_SHIFT_ON,
  KEY_GESTURE_TYPE_PC_TOGGLE_PERFORMANCE_OVERLAY, /* allowCaptureByFocusedWindow = */ false)`.
- `KeyGestureController`: the type in `initKeyGestures`' list, and on `ACTION_GESTURE_COMPLETE`:
  `sendBroadcastAsUser(new Intent("org.lineageos.pcgames.action.TOGGLE_HUD").setComponent(new
  ComponentName("org.lineageos.pcgames", "org.lineageos.pcgames.hud.HudCommandReceiver"))
  .addFlags(Intent.FLAG_RECEIVER_FOREGROUND), UserHandle.CURRENT, "org.lineageos.pcgames.permission.CONTROL_HUD")`.

## Permissions

Privileged (`etc/privapp-permissions-pcgames.xml`): `CAPTURE_VIDEO_OUTPUT`, `CAPTURE_AUDIO_OUTPUT`,
`MODIFY_AUDIO_ROUTING` and `START_FOREGROUND_SERVICES_FROM_BACKGROUND` (the start after a restart), and for the
performance overlay `ACCESS_FPS_COUNTER`, `SUBSCRIBE_TO_KEYGUARD_LOCKED_STATE` and `DUMP` (the frame times). Signed with the platform key, so
`ACCESS_SHORTCUTS`, the key mapper's `READ_PROFILES`, `INTERNAL_SYSTEM_WINDOW` and `MANAGE_ACTIVITY_TASKS` are
granted. `POST_NOTIFICATIONS` is
granted up front (`etc/pc-games-default-permissions.xml`) and can be revoked.

## Files

```
core/src/.../core/   Game (sources, shelves, search), CoverColors, ReplayBuffer, ReplayPlan (resolutions,
                     encoders, lengths, typed lengths, bitrate, memory), ReplayNames, HudPlan (overlay formats,
                     looks and settings, placement, battery power), HudFrame (readings to rows), HudFrameTimes
                     (frame times, SurfaceFlinger's latency and layer lists), HudSensors (the readers, the card
                     choice, the sampler)
src/.../             HubActivity, HubViewModel, GameSources, GameActions
src/.../ui/          Theme, GamesPage, GameCard, Overlays (search, options, chips), ReplayPage, HudPage
src/.../replay/      ReplayService, ScreenEncoder, SystemAudioEncoder, ReplaySaver, ReplayState, ReplayReceivers
src/.../hud/         HudService, HudOverlay, HudView, HudReadings, FrameTimeSource, HudState, HudReceivers
etc/                 privileged and default permissions
tools/typecheck.sh   compiles core and src on the host, no Android build
```

## Checking without a build

`tools/typecheck.sh` compiles `core/` and `src/` with the tree's Kotlin compiler and Compose plugin against the
prebuilt androidx jars and the framework, coroutines and MediaProvider jars of a previous build
(`out/soong/.intermediates`), with Task Manager's `core/` sources (`PcTaskManagerCore` in Soong). It builds no APK.

## Not done yet

- The controller's Home button and the quick panel over a running game (resume, save the replay, key mapper,
  quit), and the keyboard shortcut Meta+Alt+R to save the replay: both are new gestures in frameworks/base's
  `KeyGestureController`, which send `OPEN_HUB` and `SAVE_REPLAY`.
- The microphone in the replay, mixed in when saving, and a longer recording started and stopped by hand.
- Play time and a "Continue" shelf (`UsageStatsManager` for Android games, the compositor's window focus for
  Linux ones).
- Key mapper profiles edited from the hub.
- Performance overlay: Linux games under "Games" (PcWayland's window activity would need to carry the app's
  shortcut id), the processor's power (RAPL needs a root helper), the Shift+F12 gesture in frameworks/base (see "The
  shortcut"), changing that key from the page, and SELinux rules for enforcing mode: the device is permissive, and
  `platform_app` needs read access to `/proc/stat`, `/proc/net/dev`, `/sys/class/hwmon`, `/sys/class/thermal`,
  cpufreq and the DRM card folders, which carry the generic `sysfs` label (the same gap Task Manager has), to
  `vendor.pc.gpu.render_node` (`vendor_pc_gpu_prop`), and SurfaceFlinger needs to write the dump into the app's pipe.
- Each game of the Steam library on its own (a `steam_library` request to pc-containerd) and Flatpak games.

## License

Apache License 2.0 (`LICENSE`).

## Credits

- [Jetpack Compose](https://developer.android.com/jetpack/compose) and AndroidX: the prebuilts of this tree.
- AOSP's SystemUI screen recorder (`RecordingService`, `ScreenMediaRecorder`, `ScreenInternalAudioRecorder`) and
  `AudioPlaybackCaptureConfiguration` were read for how a recording and a playback capture are set up; no code was
  taken.
- [NVIDIA ShadowPlay](https://www.nvidia.com/en-us/geforce/geforce-experience/shadowplay/) and AMD ReLive: the
  idea of a replay that is always recording; no code or design was taken.
- [MangoHud](https://github.com/flightlessmango/MangoHud): the idea of a performance overlay in a corner of the game,
  of the frame time graph and of the 1% low; no code or design was taken.
- RivaTuner Statistics Server: the idea of the classic format (outlined text, a color per measure); no code or design
  was taken.
