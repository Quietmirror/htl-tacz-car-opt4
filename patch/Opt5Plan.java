package com.htl.taczaddon.lib.client;

import com.mojang.blaze3d.vertex.VertexConsumer;

/** Overlay for IndexedMesh.Plan. No precision reduction: pack two pairs only
 * when both integer indices fit exactly. Wide routes use the original draw loop. */
final class Opt5Plan {
    final int[] corners;
    final char[] pos,normal;
    final int opt5Bits;

    Opt5Plan(int[] route,char[] p,char[] n){
        pos=p;normal=n;
        if(route!=null && route.length>=256 && (route.length&1)==0 && p.length>0 && n.length>0
            && !Boolean.getBoolean("htltacz.disableOpt5") && !Boolean.getBoolean("htltacz.wideIndices")) {
            int b=32-Integer.numberOfLeadingZeros(n.length-1);
            if(b<=16 && p.length<=(1<<(16-b))) {
                int[] small=new int[route.length>>>1];
                for (int i=0;i<small.length;i++) {
                    int a=route[2*i], c=route[2*i+1];
                    int lo=((a>>>16)<<b)|(a&65535);
                    int hi=((c>>>16)<<b)|(c&65535);
                    small[i]=lo|(hi<<16);
                }
                corners=small;opt5Bits=b;return;
            }
        }
        corners=route;opt5Bits=-1;
    }
    int opt5$count(){return opt5Bits<0?corners.length:corners.length*2;}
    int opt5$tag(int i) {
        int b=opt5Bits;
        if(b<0)return corners[i];
        int x=(corners[i>>>1]>>>((i&1)*16))&65535;
        return ((x>>>b)<<16)|(x&((1<<b)-1));
    }
    void opt5$emit(VertexConsumer sink,float[] data,float[] xyz,float[] normals,int light,int overlay,int color){
        int b=opt5Bits,mask=(1<<b)-1;
        for(int i=0,k=3;i<corners.length;i++,k+=16){
            int word=corners[i], a=word&65535, c=word>>>16;
            int p=(a>>>b)*3,n=(a&mask)*3;
            sink.addVertex(xyz[p],xyz[p+1],xyz[p+2],color,data[k],data[k+1],overlay,light,
                normals[n],normals[n+1],normals[n+2]);
            p=(c>>>b)*3;n=(c&mask)*3;
            sink.addVertex(xyz[p],xyz[p+1],xyz[p+2],color,data[k+8],data[k+9],overlay,light,
                normals[n],normals[n+1],normals[n+2]);
        }
    }
}
