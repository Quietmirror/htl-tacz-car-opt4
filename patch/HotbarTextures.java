package com.htl.taczaddon.lib.client;

import com.tacz.guns.client.resource.GunDisplayInstance;
import com.tacz.guns.client.resource.index.ClientAttachmentIndex;
import com.tacz.guns.client.resource.pojo.display.gun.GunDisplay;
import com.tacz.guns.client.resource.pojo.display.attachment.AttachmentDisplay;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import java.lang.reflect.Field;

// This file supplies only the added helpers. The original tick, reset, seen,
// model warm-up, texture handling, and all optional mod hooks stay in the jar.
final class HotbarTextures {
    private static String[] opt$suffixes;
    private static boolean opt$resolved;
    private static Field opt$gunDescription, opt$partDescription;
    private static ResourceLocation[] opt$queue;
    private static int opt$size;
    public static native void offer(Minecraft mc, ResourceLocation id);
    public static native boolean bodyTexture(ResourceLocation id);

    private static Field opt$field(Class<?> owner, Class<?> type) {
        try {
            Field f = owner.getDeclaredField("display");
            return f.getType() == type && f.trySetAccessible() ? f : null;
        } catch (NoSuchFieldException | RuntimeException | LinkageError unavailable) {
            return null;
        }
    }
    private static void opt$resolve() {
        if (opt$resolved) return;
        opt$resolved = true;
        if (!Boolean.getBoolean("htltacz.syncPreload")) {
            opt$gunDescription = opt$field(GunDisplayInstance.class, GunDisplay.class);
            opt$partDescription = opt$field(ClientAttachmentIndex.class, AttachmentDisplay.class);
        }
    }
    // warmUpRuntime already scheduled the model. Reading the immutable metadata
    // avoids waiting for TaCZ's modelWarmUpTask on the client thread. Actual
    // renderers and any unknown/modified implementations keep the stock getter.
    private static ResourceLocation opt$gunTexture(GunDisplayInstance gun) {
        opt$resolve();
        if (opt$gunDescription != null && gun.getClass() == GunDisplayInstance.class) {
            try {
                GunDisplay meta = (GunDisplay)opt$gunDescription.get(gun);
                if (meta != null) {
                    ResourceLocation id = meta.getModelTexture();
                    if (bodyTexture(id)) return id;
                }
            } catch (IllegalAccessException | RuntimeException | LinkageError ignored) {
                opt$gunDescription = null;
            }
        }
        return gun.getModelTexture();
    }
    private static ResourceLocation opt$partTexture(ClientAttachmentIndex index) {
        opt$resolve();
        if (opt$partDescription != null && index.getClass() == ClientAttachmentIndex.class) {
            try {
                AttachmentDisplay meta = (AttachmentDisplay)opt$partDescription.get(index);
                if (meta != null) {
                    index.warmUp();
                    return meta.getTexture();
                }
            } catch (IllegalAccessException | RuntimeException | LinkageError ignored) {
                opt$partDescription = null;
            }
        }
        return index.getModelTexture();
    }
    private static void opt$startOffers() {
        if (opt$queue == null) opt$queue = new ResourceLocation[16];
        else java.util.Arrays.fill(opt$queue,0,opt$size,null);
        opt$size = 0;
    }
    private static void opt$offerOnce(Minecraft mc, ResourceLocation id) {
        if (id == null) return;
        for (int i=0; i<opt$size; i++) if (id.equals(opt$queue[i])) return;
        if (opt$size < opt$queue.length) opt$queue[opt$size++] = id;
        offer(mc,id);
    }

    private static String[] opt$bodyTextures() {
        if (opt$suffixes != null) return opt$suffixes;
        boolean pbr;
        try {
            ClassLoader cl = HotbarTextures.class.getClassLoader();
            pbr = Boolean.getBoolean("htltacz.preloadPbr")
                || cl == null
                || cl.getResource("net/irisshaders/iris/api/v0/IrisApi.class") != null
                || cl.getResource("net/irisshaders/iris/pbr/texture/PBRTextureManager.class") != null
                || cl.getResource("com/ssscript/taczfixes/client/render/PbrRenderer.class") != null;
        } catch (RuntimeException | LinkageError unavailable) {
            pbr = true;
        }
        // Only suppress speculative work. The files and normal on-demand path
        // stay untouched, even for unrecognized renderers.
        return opt$suffixes = pbr ? new String[]{".png", "_s.png", "_n.png"} : new String[]{".png"};
    }
}
