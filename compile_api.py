"""Minimal compile-time signatures. Nothing generated here enters the mod JAR."""

from pathlib import Path


def signatures(root: Path) -> list[Path]:
    files = []

    def declare(package, definition):
        name = definition.split()[1]
        path = root.joinpath(*package.split("."), name + ".java")
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(
            f"package {package};\npublic {definition}\n", encoding="utf-8"
        )
        files.append(path)

    mc = "net.minecraft"
    client = mc + ".client"
    res = mc + ".resources.ResourceLocation"
    draw = "com.mojang.blaze3d"
    vertex = draw + ".vertex"
    tacz = "com.tacz.guns.client.resource"
    shader = client + ".renderer.ShaderInstance"

    declare("org.joml", """class Matrix4f {
        public native float m02();
        public native float m12();
        public native float m22();
    }""")
    declare("org.spongepowered.asm.mixin.extensibility", "interface IMixinInfo {}")
    declare(mc, """class Util {
        public static native java.util.concurrent.ExecutorService backgroundExecutor();
    }""")
    declare(mc + ".resources", """class ResourceLocation {
        public native String getNamespace();
        public native String getPath();
        public native boolean equals(Object value);
    }""")
    declare(mc + ".world.phys", "class Vec3 { public double x, y, z; }")
    declare(mc + ".util", """class Mth {
        public static native float cos(float angle);
        public static native float sin(float angle);
    }""")
    declare(client, "class Minecraft {}")
    declare(client + ".multiplayer", "class ClientLevel {}")
    declare(client + ".renderer", "class ShaderInstance {}")
    declare(client + ".renderer", """class GameRenderer {
        public static native ShaderInstance getPositionTexShader();
    }""")
    declare(client + ".renderer.texture", "class OverlayTexture { public static int NO_OVERLAY; }")
    declare(client + ".gui", """class GuiGraphics {
        public native void setColor(float r, float g, float b, float a);
        public native com.mojang.blaze3d.vertex.PoseStack pose();
    }""")
    declare(draw + ".systems", f"""class RenderSystem {{
        public static native void enableBlend();
        public static native void defaultBlendFunc();
        public static native void setShaderTexture(int slot, {res} texture);
        public static native void setShader(java.util.function.Supplier<{shader}> shader);
        public static native boolean isOnRenderThread();
    }}""")
    declare(vertex, """class PoseStack {
        public static class Pose { public native org.joml.Matrix4f pose(); }
        public native Pose last();
        public native void pushPose();
        public native void popPose();
        public native void scale(float a, float b, float c);
        public native void translate(float a, float b, float c);
    }""")
    declare(vertex, """interface VertexConsumer {
        VertexConsumer addVertex(float x, float y, float z);
        void addVertex(float x, float y, float z, int c, float u, float v,
                       int overlay, int light, float nx, float ny, float nz);
        VertexConsumer setColor(int c);
        VertexConsumer setColor(int r, int g, int b, int a);
        VertexConsumer setUv(float u, float v);
        VertexConsumer setOverlay(int bits);
        VertexConsumer setLight(int bits);
        VertexConsumer setNormal(float x, float y, float z);
        VertexConsumer setNormal(PoseStack.Pose pose, float x, float y, float z);
    }""")
    declare(vertex, "class MeshData {}")
    declare(vertex, "class VertexFormat { public enum Mode { QUADS } }")
    declare(vertex, """class DefaultVertexFormat {
        public static VertexFormat POSITION_TEX, POSITION_COLOR;
    }""")
    declare(vertex, """class BufferBuilder {
        public native VertexConsumer addVertex(org.joml.Matrix4f m, float x, float y, float z);
        public native MeshData buildOrThrow();
    }""")
    declare(vertex, """class BufferUploader {
        public static native void drawWithShader(MeshData mesh);
    }""")
    declare(vertex, """class Tesselator {
        public static native Tesselator getInstance();
        public native BufferBuilder begin(VertexFormat.Mode mode, VertexFormat format);
    }""")
    declare(tacz, f"class GunDisplayInstance {{ public native {res} getModelTexture(); }}")
    declare(tacz + ".index", f"""class ClientAttachmentIndex {{
        public native {res} getModelTexture();
        public native void warmUp();
    }}""")
    declare(tacz + ".pojo.display.gun",
            f"class GunDisplay {{ public native {res} getModelTexture(); }}")
    declare(tacz + ".pojo.display.attachment",
            f"class AttachmentDisplay {{ public native {res} getTexture(); }}")
    declare("com.htl.taczaddon.lib.client", "class MeshPass { public static boolean active; }")
    declare("com.htl.arsenalcore", f"""class GunExt {{
        public static class Attached {{
            public native {res} mesh();
            public native float duration();
            public native float rate();
            public native float lifeMax();
        }}
    }}""")
    return files
