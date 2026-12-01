# SSH Commander

[![Release](https://img.shields.io/github/v/release/ni-k1ta/ssh-commander)](https://github.com/ni-k1ta/ssh-commander/releases/latest)
![Android 8.0+](https://img.shields.io/badge/Android-8.0%2B-3DDC84?logo=android&logoColor=white)
[![License: MIT](https://img.shields.io/badge/License-MIT-blue.svg)](LICENSE)

Android app for controlling a home server: power it on with Wake-on-LAN and run predefined commands over SSH — from the app, a home screen widget or launcher shortcuts.

## Features

- **Wake-on-LAN** — sends a magic packet to the server's MAC address and (optionally) waits until the server is really up: first it answers ping, then the SSH port opens.
- **SSH commands** — arbitrary commands (shutdown, reboot, suspend, custom scripts); password or key-based authentication, optional `sudo` password passthrough via `sudo -S`.
- **Verified shutdown** — a command flagged *Wait for host shutdown* reports the real outcome instead of "sent" or a timeout (see below).
- **Home screen widget** — either bound to a single command (tap to run, live status and a cancel button on the widget) or a quick menu with all commands.
- **Server details reuse** — IP, SSH port, user, login method, MAC and broadcast address are taken from commands you already saved: a new command is pre-filled when there is one server, and the editor offers chips to fill in any known server.
- **Notifications** — progress and the final result of power actions (Android 13+ asks for permission once).
- **App shortcuts** — the first four commands are available from the launcher icon; any command can be pinned as a separate home screen shortcut.
- **Built-in key generation** — create an SSH key pair on the device and copy the public key.

## Power on / power off with confirmation

Both actions go through the same state machine, shared by the app, the quick menu, shortcuts and widgets:

**Sending → Waiting → Succeeded / Failed / Timed out / Cancelled**

Progress (seconds elapsed, consecutive unanswered checks, packets sent) is shown in the app, in a notification and on the widget. Waiting runs in a short foreground service, so it keeps going after the app or menu is closed; it can be cancelled at any moment from the app, the notification or the widget (✕). Cancelling stops waiting only — the command that was already sent is not undone.

**Shutdown** (SSH command with *Wait for host shutdown*):
1. Connect and send the command. Connection or authentication errors, or a non-zero exit within ~2 s (e.g. `sudo` wants a password), are failures. The connection dropping after the command was sent is expected — `sshd` stops a few seconds into shutdown — and counts as sent.
2. Ping the host once a second. The host is considered off after *N* consecutive unanswered pings (default 5). A closed port 22 is **not** used as a signal: `sshd` stops well before the machine actually powers off.
3. If that doesn't happen within the timeout (default 180 s) the result is *"Did not power off in N s"*, with a hint whether the host still answers (e.g. hung during shutdown).

**Wake-on-LAN** (with *Wait for power on*, needs the server IP):
1. Send the magic packet; repeat every 10 s during the first minute until the host answers.
2. Wait for a ping reply, then for the SSH port to open. Only then the result is *"Powered on"*.
3. Timeout (default 240 s) → *"Did not power on in N s"*.

All parameters — IP, MAC, broadcast address, SSH port, timeouts, number of checks, resend interval — are set per command in the editor. Existing commands that look like a shutdown (`poweroff`, `halt`, `shutdown`) get the wait flag automatically on upgrade; other commands behave exactly as before.

Reachability is checked with the system `ping` binary (`ping -c 1 -W 1`) rather than `InetAddress.isReachable()`: without root, `isReachable` often silently falls back to a TCP connection to port 7 and cannot tell "no reply" from "phone has no network". `ping` works without root on Android and has distinct exit codes (0 — reply, 1 — no reply, other — error); errors are not counted as "host down", so losing Wi-Fi never turns into a false "powered off".

## Installation

Download `SSHCommander.apk` from the [latest release](https://github.com/ni-k1ta/ssh-commander/releases/latest) and install it on the device, or via ADB:

```sh
adb install -r SSHCommander.apk
```

Requires Android 8.0 (API 26) or newer.

## Server setup

### Wake-on-LAN

Enable *Wake on LAN* in the BIOS/UEFI, then on the server:

```sh
sudo ethtool -s <iface> wol g
# persist with NetworkManager
nmcli c modify <connection> 802-3-ethernet.wake-on-lan magic
```

Magic packets are sent as a broadcast, so the phone must be on the same LAN as the server.

### Passwordless power commands

To run power commands without a `sudo` password, add a sudoers drop-in (`sudo visudo -f /etc/sudoers.d/poweroff`):

```
user ALL=(ALL) NOPASSWD: /usr/bin/systemctl poweroff, /usr/bin/systemctl reboot, /usr/bin/systemctl suspend
```

Alternatively, mark the command as requiring a `sudo` password and the app will supply it.

### Key-based authentication

Generate a key on the *SSH key* screen and append the public key to `~/.ssh/authorized_keys` on the server.

## Building from source

Requirements: JDK 17, Android SDK (API 35). Set the SDK path in `local.properties` (`sdk.dir=...`) or via `ANDROID_HOME`.

```sh
./gradlew assembleRelease
```

The APK is written to `app/build/outputs/apk/release/`.

Unit tests for the waiting state machine (fake pinger, virtual time):

```sh
./gradlew testDebugUnitTest
```

Built with Kotlin, Jetpack Compose (Material 3) and [JSch](https://github.com/mwiede/jsch).

## Security notes

- Passwords and the private key are stored in app-private storage; Android backup is disabled.
- Server host keys are **not verified** (equivalent to `StrictHostKeyChecking=no`). This is acceptable on a trusted home network but not for servers exposed to the internet.

## License

[MIT](LICENSE)
