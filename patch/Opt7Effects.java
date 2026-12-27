package com.htl.taczaddon.lib.client;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.texture.OverlayTexture;

/** Use the full-vertex overload only for the standard additive entity layer.
 * Retain the chained calls for wrappers and every other render path. */
public final class Opt7Effects {
    private static final boolean OFF = Boolean.getBoolean("htltacz.disableOpt7")
        || Boolean.getBoolean("htltacz.disableOpt6") || Boolean.getBoolean("htltacz.disableOpt5")
        || Boolean.getBoolean("htltacz.disableOpt4") || Boolean.getBoolean("htltacz.directFxVertices");
    private Opt7Effects() {}

    // The four-channel BufferBuilder setter stores each component as a byte.
    private static int argb(int r,int g,int b,int a) {
        return (a<<24) | ((r&255)<<16) | ((g&255)<<8) | (b&255);
    }

    private static int shade(int r,int g,int b,int a,float k) {
        return argb((int)(r*k),(int)(g*k),(int)(b*k),a);
    }
    private static void send(VertexConsumer out,float[] src,int offset,int rgba,int light) {
        out.addVertex(src[offset],src[offset+1],src[offset+2],rgba,src[offset+3],src[offset+4],
            OverlayTexture.NO_OVERLAY,light,0f,1f,0f);
    }

    static boolean submit(VertexConsumer sink,int[] rgba,int[] order,float[] vertices,
                          int light,boolean liner,boolean additive,float[] coverage) {
        if (OFF || !additive || liner || !MeshPass.active || sink==null
                || sink.getClass()!=BufferBuilder.class) return false;
        int r=rgba[0],g=rgba[1],b=rgba[2],a=rgba[3],overlay=OverlayTexture.NO_OVERLAY;
        if (coverage==null) {
            int color=argb(r,g,b,a);
            for(int vi:order) {
                int i=vi*5;
                sink.addVertex(vertices[i],vertices[i+1],vertices[i+2],color,vertices[i+3],vertices[i+4],
                    overlay,light,0f,1f,0f);
            }
        } else {
            // One triangle supplies two quads. Validate each pattern before
            // reusing three coverage colors, preserving the exact input order.
            int j=0;
            for(;j<=order.length-8;j+=8) {
                int x=order[j],y=order[j+1],z=order[j+2];
                if (order[j+3]!=z || order[j+4]!=z || order[j+5]!=y || order[j+6]!=x || order[j+7]!=x)
                    break;
                int colorX=shade(r,g,b,a,coverage[x]),colorY=shade(r,g,b,a,coverage[y]),colorZ=shade(r,g,b,a,coverage[z]);
                int p=x*5,q=y*5,s=z*5;
                send(sink,vertices,p,colorX,light);
                send(sink,vertices,q,colorY,light);
                send(sink,vertices,s,colorZ,light);
                send(sink,vertices,s,colorZ,light);
                send(sink,vertices,s,colorZ,light);
                send(sink,vertices,q,colorY,light);
                send(sink,vertices,p,colorX,light);
                send(sink,vertices,p,colorX,light);
            }
            for(;j<order.length;j++){
                int vi=order[j];
                send(sink,vertices,5*vi,shade(r,g,b,a,coverage[vi]),light);
            }
        }
        return true;
    }
}
