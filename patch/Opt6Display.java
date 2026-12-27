package com.htl.taczaddon.lib.client;

import com.htl.arsenalcore.ArsenalData;
import com.htl.taczaddon.skin.SkinSlot;
import com.mojang.blaze3d.systems.RenderSystem;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.client.resource.GunDisplayInstance;
import com.tacz.guns.item.ModernKineticGunItem;
import java.util.Optional;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;

/** Scope: one held Arsenal gun, one first-person draw, render thread only.
 * Only the display lookup at GunFx.render is redirected. Never cache state
 * machines, time, poses, layer selection, event state, visibility or light. */
public final class Opt6Display {
    private static final boolean OFF = Boolean.getBoolean("htltacz.disableOpt6")
        || Boolean.getBoolean("htltacz.disableOpt5") || Boolean.getBoolean("htltacz.disableOpt4")
        || Boolean.getBoolean("htltacz.directFxDisplay");
    private static ItemStack owner;
    private static CompoundTag payload;
    private static String gun, skin;
    private static int kills, scope;
    private static Optional<GunDisplayInstance> display;
    private Opt6Display(){}

    public static void end() {
        if (OFF || !RenderSystem.isOnRenderThread()) return;
        ++scope;
        owner=null; payload=null; gun=null; skin=null; display=null;
    }
    public static void begin(ItemStack stack) {
        if (OFF || !RenderSystem.isOnRenderThread()) return;
        end();
        if (MeshPass.active && stack!=null && stack.getItem().getClass()==ModernKineticGunItem.class)
            owner=stack;
    }
    public static Optional<GunDisplayInstance> resolve(ItemStack stack) {
        if (OFF || !RenderSystem.isOnRenderThread() || !MeshPass.active || stack==null || stack!=owner)
            return TimelessAPI.getGunDisplay(stack);
        CompoundTag tag=ArsenalData.view(stack);
        String id=tag==null ? "" : tag.getString("GunId");
        if (!id.startsWith("htl_arms:")) {
            display=null;
            return TimelessAPI.getGunDisplay(stack);
        }
        String appearance=tag.getString("GunDisplayId");
        int progress=SkinSlot.kills(stack);
        if (display!=null && payload==tag && progress==kills && gun.equals(id) && skin.equals(appearance))
            return display;
        int generation=scope;
        display=null;
        Optional<GunDisplayInstance> result=TimelessAPI.getGunDisplay(stack);
        if (generation==scope && owner==stack && result.isPresent()) {
            payload=tag; gun=id; skin=appearance; kills=progress; display=result;
        }
        return result;
    }
}
