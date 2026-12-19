package dev.buildingmod.macro.homes;

/** Normalises dimension names so "ResourceKey[minecraft:dimension / minecraft:overworld]" == "minecraft:overworld". */
public final class Dimensions {
    private Dimensions() {}

    public static String normalize(String dim) {
        if (dim == null) return "";
        String d = dim.trim();
        int slash = d.lastIndexOf(" / ");
        if (slash >= 0) d = d.substring(slash + 3);
        if (d.endsWith("]")) d = d.substring(0, d.length() - 1);
        if (!d.isEmpty() && !d.contains(":")) d = "minecraft:" + d;
        return d;
    }

    public static boolean same(String a, String b) {
        return normalize(a).equals(normalize(b));
    }
}
