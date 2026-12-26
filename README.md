# DistroDroid

Run Linux distributions on Android **without root** using PRoot.

## Features
- Install real Linux distros: **Debian**, **Arch Linux**, **Kali Linux (with tools)**, **Gentoo**, **Linux Mint**
- **Import your own rootfs/ISO image** (.tar, .tar.gz, .tar.xz, .tar.zst, .iso)
- Real installation flow (download → extract → configure)
- Full internet access inside distros (no root required)
- Built-in terminal
- One-tap launch / stop / remove

## How it works
DistroDroid uses [PRoot](https://proot-me.github.io/) to run Linux userlands inside Android's app sandbox. No root, no chroot, no kernel modifications. Networking uses the Android host network, so `apt`, `pacman`, `curl`, etc. work normally.

## Install (APK)
1. Download the latest `DistroDroid.apk` from [Releases](../../releases/latest).
2. On your phone, open the APK and allow installation from unknown sources if prompted.
3. Open **DistroDroid**.

## Installing a distro
1. Tap **Install Distro**.
2. Pick a distro (Debian / Arch / Kali / Gentoo / Mint) or **Import custom image**.
3. Tap **Install** and wait for download + extraction + setup to finish.
4. Tap **Open** to launch the shell.

> Disk space: Debian ~400MB, Arch ~600MB, Kali (full tools) ~2-6GB, Gentoo ~800MB, Mint ~500MB (plus your own imports).

## Importing your own ISO / rootfs
- Tap **Install Distro** → **Import custom image**.
- Select a local file: `.tar`, `.tar.gz`, `.tgz`, `.tar.xz`, `.tar.zst`, or `.iso`.
- For **rootfs tarballs** (recommended): DistroDroid extracts them as the distro filesystem.
- For **.iso** images: DistroDroid extracts the live filesystem when possible (squashfs/rootfs inside the ISO). Bootable installer ISOs that don't contain a portable rootfs may not produce a usable shell; for those, use a rootfs tarball or a QEMU-based VM app.

## Notes
- **No root required.**
- **Internet works** inside the distro via the host network.
- Kali "with tools" installs the full Kali Nethunter rootfs (large download).
- Linux Mint is provided as an Ubuntu ARM64 base configured with Mint-style setup (Mint does not publish official ARM64 rootfs images).
- Gentoo resolves the latest stage3 arm64 openrc build at install time.
- Some programs that need kernel features (systemd as PID 1, Docker daemon, kernel modules) won't work under PRoot; package management and most userland tools do.

## Build from source
Requires: `aapt2`, `javac` (JDK 17+), `d8`, `apksigner`, `keytool`, `aarch64-linux-android-clang`, Android platform jar (android-33).

```sh
./build.sh
```

Output: `DistroDroid.apk`

## License
MIT
