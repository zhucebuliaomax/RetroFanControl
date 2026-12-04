# Fan Curve Control Runtime

## Ownership model

RetroControl evaluates two independent curve paths and arbitrates their outputs:

1. The active application fan curve, driven by CPU/GPU average temperature, runs
   while the device is interactive and an application curve is enabled.
2. The USB thermal curve, driven by `usb-therm`, runs independently whenever USB
   thermal control is enabled and external power is connected (both while
   interactive and during screen-off charging).

When both paths are eligible, RetroControl evaluates each with its own sampling
timer, `FanResponseController`, and `FanSensorHealth`, then applies
`max(applicationOutput, usbOutput)`.

`KernelFanThermalController` discovers every thermal trip across all
`/sys/class/thermal/thermal_zone*` nodes whose cooling device type is `pwm-fan`.
It stores original trip temperatures, temporarily disables each affected zone,
raises the fan-bound trips to 125°C, and restores the intended zone mode.
Non-USB zones remain enabled by default so unrelated throttling and protection
continue to work; USB zones are disabled because RetroControl owns their fan
policy. A user option can disable broader CPU/GPU thermal protection, but that
is separate from fan ownership. Ownership is lightly verified on unlock, power
connection, and periodically while active, re-acquiring automatically if drift
is detected.

## Temperature input

Thermal-zone discovery is dynamic and cached. Zone `type` values are classified as CPU, GPU, DDR, battery, USB, or ignored. Each sample still opens every selected zone's `temp` file.

The application curve uses the hotter of:

- Average temperature of discovered CPU readings (`SocThermalMode.AVERAGE`).
- Average temperature of discovered GPU readings (`SocThermalMode.AVERAGE`).

Using the component-wide average aligns the control input with sustained thermal
load (and the overlay average readout) while filtering out brief single-core
boost spikes. The USB curve and telemetry display both use the same explicit USB
sensor selector (`usb-therm` preferred, then `usb-*`, then first USB reading).

Current application temperature sampling interval is **1 second** during ordinary
interactive use, **500 ms** while the telemetry overlay is visible, and **3
seconds** for the safe below-curve recheck. USB thermal sampling is **2 seconds**
while interactive and charging, **1 second** during active screen-off charging,
and **8 seconds** during screen-off when the battery is full and USB temperature
is safely below its curve start point. Five seconds after screen-off, no thermal
sensor is sampled if external power is disconnected.

## Curve and response algorithm

Fan curves use linear interpolation between temperature/output points, with a
default **4°C start/stop hysteresis** once spinning (below the first curve point,
the fan holds the first point's output until cooling to `firstPoint - 4°C`,
then stops). The final point's output is held above the final temperature.

The application and USB paths each have their own `FanResponseController` with
immediate reset when the selected configuration changes, **4°C start/stop
hysteresis**, and a **4-percentage-point output deadband** (always bypassed when
crossing 0%):

- **Application curve (`FanResponseController()`)**:
  - An **8-second** sliding median window (retaining at least 3 samples so slow
    3-second below-start polling cannot let single-sample spikes penetrate).
  - Rate-limited gentle ramping: **2%/second** ramp-up and **2%/second**
    ramp-down.
- **USB curve (`FanResponseController.forUsbThermal()`)**:
  - A **5-second** sliding median window (retaining at least 3 samples).
  - Rate-limited ramping: **4%/second** ramp-up and **2%/second** ramp-down.

## USB overheat slow-charging linkage

An optional setting (`usbThermalSlowChargeEnabled`, off by default) monitors
`usb-therm` while USB thermal control is enabled and external power is connected.
If `usb-therm` reaches **55°C**, RetroControl temporarily enables slow charging
via `ChargeSpeedController`, restoring normal charging once `usb-therm` cools to
**48°C** or below (or immediately on unplug / setting disable / service stop).
If the user has manually enabled slow charging, manual slow charging is always
preserved.

## Output path and write rate

Preferred output discovery searches root-visible hwmon devices for names matching a PWM fan and writes:

```text
/sys/class/hwmon/hwmon*/pwm1
```

The 0–100% output is mapped to `0..255` with a minimum reliable non-zero PWM
floor (`38/255`) so low non-zero curves do not stall the blower. If no PWM node
is found or the write fails, the fallback writes a quantized `0..max_state`
value to:

```text
/sys/class/thermal/cooling_device*/cur_state
```

`FanController.writePercent` caches the last verified physical output and skips
unchanged writes. Each changed output is issued through a libsu command and
verified by readback.

## Screen-off behavior

`SCREEN_OFF` immediately disables the telemetry overlay, persists its disabled
setting, and refreshes the overlay Quick Settings tile. After a five-second grace
period, foreground-app polling and presentation telemetry stop.

If external power is disconnected, the fan loop is cancelled and awaited before
the service performs a one-shot verified shutdown: physical PWM is written to zero
and the `pwm-fan` cooling device `cur_state` is written and read back as zero. CPU,
GPU, USB, CPU-frequency, joystick-thermal, and foreground-app sampling are then
dormant, leaving only event receivers able to wake the service.

If external power is connected, the application curve remains suspended and USB
thermal control continues at the normal one-second interactive sampling cadence.
CPU-frequency and foreground-app sampling remain stopped. Connecting power while
already suspended starts an immediate USB sample; disconnecting power cancels the
fan loop and performs the verified zero-output shutdown. Unlock restores the
interactive samplers.

## Current idle cases

- Application curve disabled and USB ineligible: no thermal samples; zero is
  written only when entering the unmanaged state.
- Application temperature safely below its first working point: rechecked every
  3 seconds.
- Screen off and not charging: all periodic sampling stops after five seconds.
- Stable nonzero output: unchanged physical writes are skipped.
- USB enabled but not charging: USB temperature is not sampled.

## Safety constraints for optimization

- USB thermal control must remain active during charging, including while the screen is off.
- USB sampling can stop when external power is disconnected.
- Application thermal sampling can pause when its curve is disabled or when a safe, explicit below-start condition is maintained, but restart conditions must not depend on a sensor that is no longer being sampled.
- Kernel fan-trip suppression must be verified at service start and after relevant kernel/device lifecycle events.
- A failed ownership verification should use a conservative fallback rather than assuming repeated PWM writes can defeat an unknown kernel policy.
- CPU/GPU thermal throttling and emergency protections must remain independent unless the user explicitly disables them.
