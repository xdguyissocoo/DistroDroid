package com.distrodroid.app;

import java.util.ArrayList;
import java.util.List;

public class DistroCatalog {
    // Stable, direct rootfs URLs for aarch64. These are real distro rootfs tarballs.
    // Arch: official Arch Linux ARM generic rootfs.
    // Alpine is used internally as a helper but also offered? No, user asked for Arch Mint Kali Gentoo Debian.
    public static List<Distro> all() {
        List<Distro> list = new ArrayList<Distro>();

        list.add(new Distro(
            "debian",
            "Debian 12 (Bookworm)",
            "Stable, minimal base. Great general-purpose distro. (apt)",
            "https://github.com/termux/proot-distro/releases/download/v4.17.3/debian-bookworm-aarch64-pd-v4.17.3.tar.xz",
            380
        ));

        list.add(new Distro(
            "arch",
            "Arch Linux ARM",
            "Rolling release, minimal base. (pacman)",
            "http://os.archlinuxarm.org/os/ArchLinuxARM-aarch64-latest.tar.gz",
            650
        ));

        list.add(new Distro(
            "kali",
            "Kali Linux (with tools)",
            "Kali Nethunter rootfs (full). Includes security tools. Large download.",
            "https://kali.download/nethunter-images/current/rootfs/kali-nethunter-rootfs-full-arm64.tar.xz",
            3000
        ));

        list.add(new Distro(
            "gentoo",
            "Gentoo (stage3)",
            "Gentoo stage3 arm64 (openrc). Resolves latest automatically. (emerge)",
            "GENTOO_LATEST",
            800
        ));

        list.add(new Distro(
            "mint",
            "Linux Mint (Ubuntu base)",
            "Ubuntu ARM64 base configured with Mint-style packages. Mint has no official ARM64 rootfs.",
            "https://github.com/termux/proot-distro/releases/download/v4.17.3/ubuntu-noble-aarch64-pd-v4.17.3.tar.xz",
            450
        ));

        return list;
    }

    public static Distro byId(String id) {
        for (Distro d : all()) {
            if (d.id.equals(id)) return d;
        }
        return null;
    }
}
