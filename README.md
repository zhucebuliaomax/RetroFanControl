# ![Icon](./assets/icon.svg) RetroControl

RetroControl is an app for the **rooted** Retroid Pocket 6 that gives you full control over the cooling fan, joystick lighting, CPU frequency profiles, gamepad button layouts, and LineageOS 24 tweaks.

**Note:** Although parts of it may work on similar devices, it has only been tested on the Retroid Pocket 6 running LineageOS 23 and LineageOS 24.

### What can it do?

#### Profiles & per-app automation

Combine fan curves, joystick lighting, button layouts, and CPU frequency limits into reusable profiles (*Games* and *Other apps* by default), or override settings per app with optional switch notifications.

#### Fan curves & USB thermal control

RetroControl comes with three default fan curves: Quiet, Normal, and Performance. Every curve can be fully customized, saved, or deleted, and you can create as many custom curves as you like.

![Fan profiles](./assets/fan%20profiles.png)

Easily import or export individual controls or a full configuration backup, save a curve's current settings as its default, or reset everything with a single tap if you want a fresh start.

![Export and import curves](./assets/export&import%20curves.png)

Easily edit a fan curve by tapping and dragging control points.

<img src="./assets/edit%20curve.avif" alt="Edit curve" width="50%">

While charging, RetroControl also supports a dedicated USB thermal fan curve and optional USB overheat slow charging (temporarily switching to slow charge above 55°C and restoring below 48°C).

#### Joystick RGB & Ambilight

Configure joystick LEDs with Static, Breathing, Rainbow cycle/wave, Color cycle, Meteor, Fire, Aurora, Ocean wave, Starlight, Battery level, SoC temperature, or screen-edge **Ambilight** (with upper/lower left-stick sampling layouts). For dialog-free Ambilight screen capture on KernelSU, an optional `PROJECT_MEDIA` auto-grant module is included in [`kernelsu-retrocontrol-project-media`](kernelsu-retrocontrol-project-media/README.md).

#### CPU frequency profiles & button layouts

Frequency profiles cap each detected CPU cluster through Linux `cpufreq` sysfs nodes: **Stock** follows system defaults, while **Balanced** (85%), **Eco** (70%), and **Ultra eco** (55%) are generated from the frequencies exposed by the running kernel, alongside unlimited custom profiles.

Button layouts let you switch between Nintendo and Xbox face buttons, remap the M1/M2 back buttons, and choose Analog, Digital, or Both trigger modes per profile or per app.

#### Quick Settings tiles & telemetry overlay

Add RetroControl tiles in system Quick Settings for Fan curve, Joysticks, Button layout, Frequency profile, Ambilight, Telemetry overlay, and Charging speed (rapid/slow). Profile-backed tiles sync with the foreground app automatically: tap to toggle or cycle, and long-press to open the picker.

<img src="./assets/swtich%20profile.avif" alt="Switch profile" width="50%">

The floating overlay displays live CPU, GPU, DDR, battery, USB, and fan telemetry with quick-adjust controls so you can tweak and save fan speeds without interrupting your play.

<img src="./assets/quick%20adjust.avif" alt="Quick adjust" width="50%">

Tap the data area to switch layouts or minimize the overlay.

<img src="./assets/minimize%20overlay.avif" alt="Minimize overlay" width="50%">

#### RP6 Tweaks

Includes built-in LineageOS 24 fixes for the Retroid Pocket 6: auto-rotation sensor orientation fix, launcher fixed-landscape recents fix, and customizable third-party launcher icon masks.

## Fan control strategy

Temperature readings pass through a 3-second sliding-window median filter (evaluating once at least 3 samples or 3 seconds of data are collected) to filter out transient spikes. Curves apply 4°C start/stop hysteresis and a 3% output deadband (zero-boundary crossings bypass the deadband) to prevent speed hunting. Accepted target changes ramp asymmetrically—2 seconds when ramping up and 5 seconds when ramping down—with a minimum reliable PWM floor (38/255) for non-zero output.

While the screen is on and external power is connected, RetroControl evaluates the application curve and the USB thermal curve independently and applies the higher output (`max(app, usb)`). After the screen has remained off for 5 seconds, the application curve is suspended while the USB curve continues protecting the port during charging; when neither source is active, fan output is set to 0%.

Before taking over, the service journals the kernel's native `pwm-fan` thermal trip points, zone modes, and governors, and restores them cleanly on service stop or after 5 seconds of missing sensor readings. See [RP6 Kernel Thermal Strategy](docs/RP6%20Kernel%20Thermal%20Strategy.md) for the device-tree baseline and handback details.

## Build and test

Other devices may expose different thermal-zone names or fan-control nodes; read the [device adaptation guide](app/src/main/java/io/github/zhucebuliaomax/retrocontrol/hardware/DEVICE_ADAPTATION.md) before testing.

```shell
./gradlew :app:assembleDebug
./gradlew :app:assembleRelease     # You need to bring your own signing key for the release build.
./gradlew :app:testDebugUnitTest
python3 tools/rp6_release_check.py --build --serial SERIAL   # Build and verify signed Release on a rooted RP6
```

## Disclaimer

This tool has only been tested on the **Retroid Pocket 6 running LineageOS**, not Stock OS or other devices. It requires root access to read the relevant sysfs nodes and control the device.

It reads thermal sensors and writes fan, joystick LED, gamepad, charging, and `cpufreq` controls through sysfs. While its service is active, it suppresses kernel trips bound specifically to the fan and manages fan output according to the screen and power state. The optional thermal-protection override also disables the fan-owning CPU/GPU thermal zones and their other bindings. Incorrect fan curves, frequency limits, or disabled thermal protections may affect cooling, stability, battery life, and hardware safety, so use it at your own risk.

This project originally started as a fork of [Retroid-Pocket-6-Lineage-OS-Fan-and-RGB-Control](https://github.com/hasan-ege/Retroid-Pocket-6-Lineage-OS-Fan-and-RGB-Control), but after heavy modifications, very little of the original code remains, so I decided to publish it as a standalone repository.

Certain hardware configuration values and frequency parameters are referenced from [ClusterTune](https://github.com/AurelioB/ClusterTune), while the rest of the code is an independent, clean-room implementation and contains no source code from ClusterTune.

All code was generated by AI, but the icon was drawn by me.

## License

See [LICENSE](LICENSE).
