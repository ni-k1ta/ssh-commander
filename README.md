# SSH Commander

![Android 8.0+](https://img.shields.io/badge/Android-8.0%2B-3DDC84?logo=android&logoColor=white)
[![Release](https://img.shields.io/github/v/release/ni-k1ta/ssh-commander)](https://github.com/ni-k1ta/ssh-commander/releases/latest)
[![License: source-available](https://img.shields.io/badge/License-source--available-blue.svg)](LICENSE)

Control your home server from the phone: power it on with Wake-on-LAN, shut it down or reboot it, and run your own commands over SSH. Every power action tells you how it really ended: *Powered on*, *Powered off*, *Rebooted*, or what went wrong.

Run commands from the app, home screen widgets, the Quick Settings tile or launcher shortcuts.

<p>
  <img src="app/screenshots/list_light.png" width="200" alt="Command list with a power-on in progress">
  <img src="app/screenshots/edit_command_light.png" width="200" alt="Editing a shutdown command">
  <img src="app/screenshots/server_dark.png" width="200" alt="Server settings">
  <img src="app/screenshots/list_dark.png" width="200" alt="Command list, dark theme">
</p>

## Features

- **Servers and commands.** Enter a server's address, SSH login and MAC once; commands just pick the server.
- **Verified power actions.** Wake-on-LAN waits until the server answers ping and SSH. Shutdown waits until it stops answering. Reboot waits for both. Progress and a *Cancel* button are shown in the app, in a notification and on the widget.
- **Server status.** An *online / off* indicator in the app, on widgets and in the tile.
- **Widgets.** A server toggle (power on or shut down), a single command, or a menu of all commands.
- **Quick Settings tile** and **launcher shortcuts.**
- **Easy setup.** Network scan for SSH servers, MAC and broadcast read from the server in one tap, switch to key login in one tap, drag to reorder commands.
- **Confirmation** before one-tap launches, set per command.
- **Export and import** of servers, commands and the key, optionally encrypted with a password.
- **English and Russian interface.** Follows the system language on first launch (Russian for Russian, English for any other); can be changed in *Settings*.

## Installation

Download `SSHCommander.apk` from the [latest release](https://github.com/ni-k1ta/ssh-commander/releases/latest) and open it on the phone. Requires Android 8.0 or newer. Updates install over the old version and keep your data.

On the server, enable Wake-on-LAN in the BIOS/UEFI and in the system:

```sh
sudo ethtool -s <iface> wol g
nmcli c modify <connection> 802-3-ethernet.wake-on-lan magic   # keep it after reboot
```

For power commands without a `sudo` password, add a sudoers rule (`sudo visudo -f /etc/sudoers.d/poweroff`):

```
user ALL=(ALL) NOPASSWD: /usr/bin/systemctl poweroff, /usr/bin/systemctl reboot, /usr/bin/systemctl suspend
```

The phone must be on the same network as the server for Wake-on-LAN.

## Privacy and security

- SSH Commander has no servers of its own and collects nothing. It talks only to the servers you add.
- Passwords and the private key are encrypted on the phone with an Android Keystore key. Android backup is disabled.
- Server host keys are remembered on first connection and checked afterwards, like `known_hosts`.
- An export without a password is plain text with your passwords and key: keep it safe or set a password.

## Support

SSH Commander is free. If it saved you a trip to the power button, you can support the author: [ni-k1ta.github.io/support](https://ni-k1ta.github.io/support/).

## License

[ni-k1ta Source-Available License](LICENSE). You may use the app, read, build and change the code for yourself and send pull requests. Publishing the app or versions of it (under any name, including with small changes) needs written permission from the author.

Third-party components (JSch, AndroidX, Material Icons) are listed in [licenses](licenses/README.md).
