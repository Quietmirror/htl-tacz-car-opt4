package com.htl.taczaddon.lib.client;

import com.htl.arsenalcore.GunExt;
import com.tacz.guns.client.resource.GunDisplayInstance;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.util.Mth;

final class GunFx {
    private static GunDisplayInstance opt$clipOwner;
    private static String[] opt$names;
    private static float[] opt$times;
    private static int opt$num;
    private static native float clipTime(GunDisplayInstance display, String name);

    // Called by the existing render scope when MeshPass.active changes,
    // including normal return and exception cleanup. No state crosses a draw.
    public static void opt$dropClips() {
        if (opt$num != 0) java.util.Arrays.fill(opt$names,0,opt$num,null);
        opt$num=0;
        opt$clipOwner=null;
    }
    private static float opt$clip(GunDisplayInstance display, String name) {
        if (!MeshPass.active || display == null || name == null || !RenderSystem.isOnRenderThread())
            return clipTime(display,name);
        if (opt$clipOwner != display) {
            opt$dropClips();
            opt$clipOwner=display;
        }
        if (opt$names == null) { opt$names=new String[16]; opt$times=new float[16]; }
        for (int i=0;i<opt$num;i++) if (name.equals(opt$names[i])) return opt$times[i];
        float t=clipTime(display,name);
        if (opt$clipOwner == display && opt$num<opt$names.length) {
            opt$names[opt$num]=name;
            opt$times[opt$num++]=t;
        }
        return t;
    }

    // draw() unconditionally returns once t > duration. Only discard the
    // non-emitter event's invisible tail. Do not shorten particles or victims.
    private static float lasts(GunExt.Attached spec) {
        float duration=spec.duration();
        float life=spec.lifeMax();
        if (duration>0f && life>=0f && (spec.mesh()!=null || spec.rate()<=0f)) return duration;
        return Math.max(duration,.05f)+life;
    }
    // Same sequence of VertexConsumer calls as the original, including wrappers.
    // Split outside the corner loop. Do not touch the separate LCD panel path.
    private static void opt$emit(VertexConsumer sink, PoseStack poses, int[] rgba,
                                 float[] original, int[] order, float[] out, int light,
                                 boolean liner, boolean additive, float[] coverage) {
        final int r = rgba[0], g = rgba[1], b = rgba[2], a = rgba[3];
        if (liner) {
            // The conduit uses original UVs; its temporary UV slots are unused.
            // drawMesh recomputes all five components before each emission.
            for (int o = 0; o + 4 < original.length; o += 5) {
                float angle = original[o + 4] * 6.2831855f;
                out[o + 3] = Mth.cos(angle);
                out[o + 4] = -Mth.sin(angle);
            }
            for (int vi : order) {
                int o = 5 * vi;
                sink.addVertex(out[o],out[o+1],out[o+2]).setColor(r,g,b,255)
                    .setUv(original[o+3],original[o+4]).setOverlay(OverlayTexture.NO_OVERLAY)
                    .setLight(light).setNormal(poses.last(),out[o+3],out[o+4],0f);
            }
        } else if (additive && coverage == null) {
            for (int vi : order) {
                int o = 5 * vi;
                sink.addVertex(out[o],out[o+1],out[o+2]).setColor(r,g,b,a)
                    .setUv(out[o+3],out[o+4]).setOverlay(OverlayTexture.NO_OVERLAY)
                    .setLight(light).setNormal(0f,1f,0f);
            }
        } else if (additive) {
            for (int vi : order) {
                int o = 5 * vi;
                float k = coverage[vi];
                sink.addVertex(out[o],out[o+1],out[o+2]).setColor((int)(r*k),(int)(g*k),(int)(b*k),a)
                    .setUv(out[o+3],out[o+4]).setOverlay(OverlayTexture.NO_OVERLAY)
                    .setLight(light).setNormal(0f,1f,0f);
            }
        } else {
            for (int vi : order) {
                int o = 5 * vi;
                sink.addVertex(out[o],out[o+1],out[o+2]).setColor(r,g,b,a)
                    .setUv(out[o+3],out[o+4]).setLight(light);
            }
        }
    }
}
