# SSH Commander

[![Release](https://img.shields.io/github/v/release/ni-k1ta/ssh-commander)](https://github.com/ni-k1ta/ssh-commander/releases/latest)
![Android 8.0+](https://img.shields.io/badge/Android-8.0%2B-3DDC84?logo=android&logoColor=white)
[![License: MIT](https://img.shields.io/badge/License-MIT-blue.svg)](LICENSE)

Android app for controlling a home server: power it on with Wake-on-LAN and run predefined commands over SSH — from the app, a home screen widget or launcher shortcuts.

## Features

- **Wake-on-LAN** — sends a magic packet to the server's MAC address.
- **SSH commands** — arbitrary commands (shutdown, reboot, suspend, custom scripts); password or key-based authentication, optional `sudo` password passthrough via `sudo -S`.
- **Home screen widget** — opens a quick menu with all commands on top of the launcher.
- **App shortcuts** — the first four commands are available from the launcher icon; any command can be pinned as a separate home screen shortcut.
- **Built-in key generation** — create an SSH key pair on the device and copy the public key.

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

Built with Kotlin, Jetpack Compose (Material 3) and [JSch](https://github.com/mwiede/jsch).

## Security notes

- Passwords and the private key are stored in app-private storage; Android backup is disabled.
- Server host keys are **not verified** (equivalent to `StrictHostKeyChecking=no`). This is acceptable on a trusted home network but not for servers exposed to the internet.

## License

[MIT](LICENSE)
