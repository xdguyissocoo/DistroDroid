package com.distrodroid.app;

public class Distro {
    public String id;
    public String name;
    public String description;
    public String installUrl; // may be null for custom
    public String arch; // arm64
    public long approxSizeMb;
    public boolean isCustom;

    public Distro(String id, String name, String description, String installUrl, long approxSizeMb) {
        this.id = id;
        this.name = name;
        this.description = description;
        this.installUrl = installUrl;
        this.arch = "arm64";
        this.approxSizeMb = approxSizeMb;
        this.isCustom = false;
    }

    public static Distro custom(String name) {
        Distro d = new Distro("custom_" + System.currentTimeMillis(), name, "Imported custom image", null, 0);
        d.isCustom = true;
        return d;
    }
}
