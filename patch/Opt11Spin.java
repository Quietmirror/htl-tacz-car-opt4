package com.htl.taczaddon.lib.client;

import com.htl.taczaddon.arms.Peacekeeper;
import net.minecraft.world.item.ItemStack;

/** Let the first-person bolt clip control roll, including while aiming.
 * Use the addon's gun id test so that paint, sights and skin stages agree. */
public final class Opt11Spin {
    private static final boolean ON = enabled();
    private Opt11Spin() {}

    private static boolean enabled() {
        for (int v = 4; v <= 11; ++v)
            if (Boolean.getBoolean("htltacz.disableOpt" + v)) return false;
        return true;
    }

    public static boolean target(ItemStack stack) {
        return ON && Peacekeeper.is(stack);
    }

    public static boolean playing(String name, ItemStack stack) {
        return "bolt".equals(name) && target(stack);
    }
}
