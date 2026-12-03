# SSH Commander

[![Release](https://img.shields.io/github/v/release/ni-k1ta/ssh-commander)](https://github.com/ni-k1ta/ssh-commander/releases/latest)
![Android 8.0+](https://img.shields.io/badge/Android-8.0%2B-3DDC84?logo=android&logoColor=white)
[![License: MIT](https://img.shields.io/badge/License-MIT-blue.svg)](LICENSE)

Android app for controlling a home server: power it on with Wake-on-LAN, shut it down or reboot it, and run predefined commands over SSH. Every power action reports its real outcome. You can start them from the app, home screen widgets, the Quick Settings tile or launcher shortcuts.

## Features

**Power control with confirmation**
- **Wake-on-LAN** — sends a magic packet and waits until the server is really up: first it answers ping, then the SSH port opens.
- **Verified shutdown and reboot** — instead of "sent" or a timeout, you get *Powered off*, *Rebooted* or a clear failure, for example when the server hung during shutdown (see below).
- **Server status** — *online / off* indicator in the app, on widgets and in the Quick Settings tile. Mode in *Settings*: always / app only / off.
- **Confirmation for one-tap launches** (per command; on by default for shutdown) — asked only from a single-command widget, a pinned shortcut, the toggle and the tile, never from the widget menu or the app.

**Launch points**
- **Home screen widgets**, three kinds:
  - **server toggle** — shows whether the server is online; a tap checks the status and offers *power on* or *shut down*;
  - **single command** — tap to run, live status and a ✕ to cancel right on the widget;
  - **menu** of all commands, in the same order as in the app.
- **Quick Settings tile** "Server" — the same toggle, in the notification shade.
- **App shortcuts** — the first four commands from the launcher icon; any command can be pinned to the home screen.
- **Notifications** — progress with a *Cancel* button and the final result.

**Easy setup**
- **Servers** (⋮ → *Servers*) — the address, SSH login, sudo password, MAC and broadcast are set once per server. A command only picks its server and keeps its own part: the script, what to wait for and the timeouts. Changing a server updates all its commands; deleting it deletes its commands too (after a warning).
- **Command order** — drag a command by its ≡ handle in the list (or use ⋮ → *Move up / down*). The widget menu and app shortcuts follow the same order.
- **Network scan** (🔍 next to the address field) — finds SSH servers in the local network and shows their name and SSH banner.
- **Typo check** — the server editor warns when the IP is not a home network address (a public address may answer ping and look "online").
- **MAC and broadcast from the server** — one button reads them over SSH (`ip addr` / `ip link`) instead of typing them by hand.
- **Input helpers** — colons in MAC and dots in IP addresses are inserted automatically; pasting a MAC in any format works.
- **Switch to key login in one tap** — like `ssh-copy-id`: the app logs in with the password once, installs its key, checks key login and switches the server (and all its commands) to the key.

**Security and data**
- **Encryption at rest** — passwords and the private key are encrypted with a key from Android Keystore.
- **Host key verification (TOFU)** — the server key is remembered on first connection and checked afterwards, like `known_hosts`.
- **Export / import** of servers, commands and the key to a file, optionally encrypted with a password (PBKDF2 + AES-GCM).

## Power actions

All actions go through one state machine shared by the app, the quick menu, shortcuts, widgets and the tile:

**Sending → Waiting → Succeeded / Failed / Timed out / Cancelled**

Progress (seconds elapsed, consecutive unanswered checks, packets sent) is shown in the app, in a notification and on the widget. Waiting runs in a short foreground service, so it keeps going after the app is closed. It can be cancelled at any time from the app, the notification or the widget (✕). Cancelling only stops the waiting; a command that was already sent is not undone.

**Shutdown** (SSH command, *Wait for: shutdown*):
1. Connect and send the command. These are failures:
   - connection or authentication errors;
   - a non-zero exit within ~2 s (e.g. `sudo` wants a password).

   The connection dropping after the command was sent is expected (`sshd` stops a few seconds into shutdown) and counts as sent.
2. Ping the host once a second. The host is off after *N* consecutive unanswered pings (default 5). A closed port 22 is **not** used as a signal: `sshd` stops well before the machine actually powers off.
3. Timeout (default 180 s) → *"Did not power off in N s"*, with a hint whether the host still answers.

**Reboot** (*Wait for: reboot*): wait until the host goes down (as for shutdown), then until it answers ping and the SSH port opens. Each phase has its own timeout.

**Wake-on-LAN** (*Wait for power on*, needs the server IP):
1. Send the magic packet; resend every 10 s during the first minute until the host answers (0 in either field turns resending off).
2. Wait for a ping reply, then for the SSH port to open. Only then the result is *"Powered on"*.
3. Timeout (default 240 s) → *"Did not power on in N s"*.

IP, MAC, broadcast and ports are set in the server; timeouts, number of checks and resend interval — per command in its editor.

Reachability is checked with the system `ping` binary (`ping -c 1 -W 1`) rather than `InetAddress.isReachable()`:
- without root, `isReachable` often silently falls back to a TCP connection to port 7;
- it also cannot tell "no reply" from "phone has no network".

`ping` works without root on Android and has distinct exit codes: 0 — reply, 1 — no reply, other — error. Errors are not counted as "host down", so losing Wi-Fi never turns into a false "powered off".

**Server status** (online / off) has three modes in *Settings*: **Always** (default), **App only** (no background or widget checks; widgets and the tile show the last status the app saw, with its time) and **Off**. In *Always* mode it is checked:
- every 15 s while the app is open;
- when you tap a toggle widget or open the shade with the tile;
- in the background for toggle widgets, about every 15 minutes (the minimum Android allows).

Results of power actions update it too. The status is checked with ping, falling back to the SSH port (for servers with ICMP blocked).

## Installation

Download `SSHCommander.apk` from the [latest release](https://github.com/ni-k1ta/ssh-commander/releases/latest) and install it on the device, or via ADB:

```sh
adb install -r SSHCommander.apk
```

Requires Android 8.0 (API 26) or newer. Upgrading keeps your commands. When upgrading to 3.0, servers are created from the details stored in existing commands (commands with the same IP and user share one server). Existing shutdown commands get *Wait for: shutdown* and confirmation automatically; other commands behave as before.

## Server setup

### Wake-on-LAN

Enable *Wake on LAN* in the BIOS/UEFI, then on the server:

```sh
sudo ethtool -s <iface> wol g
# persist with NetworkManager
nmcli c modify <connection> 802-3-ethernet.wake-on-lan magic
```

Magic packets are sent as a broadcast, so the phone must be on the same LAN as the server. The MAC and broadcast address can be read from the server with the *Get MAC and broadcast from the server* button.

### Passwordless power commands

To run power commands without a `sudo` password, add a sudoers drop-in (`sudo visudo -f /etc/sudoers.d/poweroff`):

```
user ALL=(ALL) NOPASSWD: /usr/bin/systemctl poweroff, /usr/bin/systemctl reboot, /usr/bin/systemctl suspend
```

Alternatively, mark the command as requiring a `sudo` password and the app will supply it.

### Key-based authentication

In an SSH command with password login, tap *Switch to key login*. The app generates a key if needed, installs it into `~/.ssh/authorized_keys`, verifies key login and switches all commands of that server and user to the key. Alternatively, copy the public key from the *SSH key* screen manually.

## Building from source

Requirements: JDK 17, Android SDK (API 35). Set the SDK path in `local.properties` (`sdk.dir=...`) or via `ANDROID_HOME`.

```sh
./gradlew assembleRelease
```

The APK is written to `app/build/outputs/apk/release/`.

Unit tests cover the waiting state machines (fake pinger, virtual time), input formatting, subnet and `ip` output parsing, backup encryption and data migration:

```sh
./gradlew testDebugUnitTest
```

Built with Kotlin, Jetpack Compose (Material 3), WorkManager and [JSch](https://github.com/mwiede/jsch).

## Security notes

- Passwords and the private key are encrypted with an Android Keystore key; Android backup is disabled. Use *Export* (ideally with a password) to move data to another phone.
- Server host keys are verified trust-on-first-use. If a server was reinstalled, forget its old key on the *SSH key → Known servers* screen.
- An export without a password is plain JSON that contains passwords and the private key.
- The network scan only connects to port 22 in the phone's own subnet.

## License

[MIT](LICENSE)
