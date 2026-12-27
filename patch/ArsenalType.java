package com.htl.taczaddon.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.*;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.resources.ResourceLocation;
import org.joml.Matrix4f;

final class ArsenalType {
    private static ResourceLocation ATLAS;  // Provided by the original class.
    private static final String GLYPHS = "ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789.-/ ";

    // Only draw is transplanted. Keep the native width, color, pose, atlas,
    // and the game's 1.21.1 innerBlit winding. Never batch across labels.
    public static void draw(GuiGraphics g, String text, int x, int color) {
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        g.setColor(((color >>> 16) & 255) / 255f, ((color >>> 8) & 255) / 255f,
                   (color & 255) / 255f, (color >>> 24) / 255f);
        PoseStack stack = g.pose();
        stack.pushPose();
        try {
            stack.translate(x, 0f, 0f);
            stack.scale(0.25f, 0.25f, 1f);
            Matrix4f pose = stack.last().pose();
            BufferBuilder out = null;
            int left = 0;
            for (int i = 0; i < text.length(); i++) {
                char c = Character.toUpperCase(text.charAt(i));
                int n = GLYPHS.indexOf(c);
                if (n >= 0 && c != ' ') {
                    if (out == null) {
                        RenderSystem.setShaderTexture(0, ATLAS);
                        RenderSystem.setShader(GameRenderer::getPositionTexShader);
                        out = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX);
                    }
                    float u = (n & 7) * 0.125f, v = (n >>> 3) * 0.125f;
                    float u1 = u + 0.0625f, v1 = v + 0.125f;
                    out.addVertex(pose, left,      0, 0).setUv(u, v);
                    out.addVertex(pose, left,     32, 0).setUv(u, v1);
                    out.addVertex(pose, left + 16,32, 0).setUv(u1, v1);
                    out.addVertex(pose, left + 16, 0, 0).setUv(u1, v);
                }
                left += c == '.' || c == 'I' || c == ' ' ? 12 : 20;
            }
            if (out != null) BufferUploader.drawWithShader(out.buildOrThrow());
        } finally {
            stack.popPose();
            g.setColor(1f, 1f, 1f, 1f);
        }
    }
}
