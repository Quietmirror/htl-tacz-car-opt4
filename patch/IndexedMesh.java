package com.htl.taczaddon.lib.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.Arrays;
import java.util.WeakHashMap;
import java.util.ArrayList;
import java.util.HashMap;
import java.lang.ref.WeakReference;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.Util;

/** CPU path for immutable, repeated Arsenal corners. The original sink handles
 * all serialization and batching. Transform outputs are never reused between draws. */
public final class IndexedMesh {
    private static final boolean OFF = Boolean.getBoolean("htltacz.stockMesh");
    private static final boolean DISTINCT = Boolean.getBoolean("htltacz.uniqueMeshes");
    private static final Plan SKIP = new Plan(null,null,null);
    // Only the render thread uses Cache.plans. Worker threads read immutable
    // packed arrays through weak references, and publish finished indices.
    private static volatile Cache current = new Cache();
    private static final int LIMIT = 8 * 1024 * 1024;
    private static final AtomicBoolean active = new AtomicBoolean();
    private static final AtomicInteger inflight = new AtomicInteger();
    private static final ConcurrentLinkedQueue<Ticket> waiting = new ConcurrentLinkedQueue<>();
    static final class Cache {
        final WeakHashMap<float[],Ticket> plans=new WeakHashMap<>();
        final HashMap<Integer,ArrayList<WeakReference<float[]>>> immutable=new HashMap<>();
        // Only the single worker touches these. Different skins often share
        // topology, even when their buffers and textures are distinct.
        final HashMap<Integer,ArrayList<Plan>> shapes=new HashMap<>();
        int bytes, unique;
        Plan index(float[] data) {
            int count=data.length>>>3;
            ArrayList<Plan> row=shapes.get(count);
            if(row!=null) for(Plan p:row) if(p.matches(data))return p;
            Plan p=build(data,count);
            if(p==SKIP)return p;
            int cost=4*count+2*(p.pos.length+p.normal.length)+96;
            if(bytes+cost>LIMIT || unique>=1024)return SKIP;
            if(row==null){row=new ArrayList<>(1);shapes.put(count,row);}
            row.add(p);bytes+=cost;unique++;
            return p;
        }
    }
    static final class Ticket extends WeakReference<float[]> {
        final Cache generation;
        volatile Plan plan;
        Ticket(float[] data,Cache gen){super(data);generation=gen;}
    }
    public static void invalidate(){current=new Cache();}
    // Called only at the original lazy materialization site, never in the
    // steady-state draw loop. The common vertex data is read-only; the
    // loader's matrices, wing output, animation state and GPU buffers remain
    // instance-local. Keep no strong references to inactive geometry.
    public static float[] lookup(float[] x,float[] y,float[] z,float[] u,float[] v,
                                 float[] nx,float[] ny,float[] nz) {
        if (OFF||DISTINCT||!MeshPass.active||x==null||x.length<256||x.length>65535||!RenderSystem.isOnRenderThread())return null;
        int n=x.length;
        ArrayList<WeakReference<float[]>> entries=current.immutable.get(n);
        if (entries==null || y.length!=n || z.length!=n || u.length!=n || v.length!=n ||
            nx.length!=n || ny.length!=n || nz.length!=n)return null;
        next:
        for(int k=entries.size()-1;k>=0;k--) {
            float[] p=entries.get(k).get();
            if(p==null){entries.remove(k);continue;}
            if(p.length!=n*8)continue;
            for(int i=0,j=0;i<n;i++,j+=8) {
                if(bits(p[j])!=bits(x[i])||bits(p[j+1])!=bits(y[i])||bits(p[j+2])!=bits(z[i])
                    ||bits(p[j+3])!=bits(u[i])||bits(p[j+4])!=bits(v[i])||bits(p[j+5])!=bits(-nx[i])
                    ||bits(p[j+6])!=bits(-ny[i])||bits(p[j+7])!=bits(-nz[i]))continue next;
            }
            return p;
        }
        return null;
    }
    public static void remember(float[] data) {
        if (OFF||DISTINCT||!MeshPass.active||data==null||data.length<2048||data.length>65535*8||!RenderSystem.isOnRenderThread())return;
        var table=current.immutable;
        int count=data.length>>>3;
        var row=table.get(count);
        if (row==null) {
            if(table.size()>=1024)return;
            row=new ArrayList<>(1);
            table.put(count,row);
        }
        if(row.size()<16)row.add(new WeakReference<>(data));
    }
    private static void drain() {
        do {
            try {
                Ticket t;
                while ((t=waiting.poll())!=null) {
                    Plan result=SKIP;
                    try {
                        float[] immutable=t.get();
                        if (t.generation==current && immutable!=null)
                            result=t.generation.index(immutable);
                    } catch(RuntimeException unsupported) {
                        result=SKIP;
                    } finally {
                        t.clear(); t.plan=result;
                        inflight.decrementAndGet();
                    }
                }
            } finally {active.set(false);}
        } while (!waiting.isEmpty() && active.compareAndSet(false,true));
    }
    private static void request(Cache c,float[] data){
        if(inflight.get()>=64 || c.plans.size()>=4096)return;
        Ticket t=new Ticket(data,c);
        c.plans.put(data,t);
        inflight.incrementAndGet();
        waiting.offer(t);
        if(active.compareAndSet(false,true)) {
            try {
                Util.backgroundExecutor().execute(IndexedMesh::drain);
            } catch(RuntimeException | LinkageError unavailable) {
                Ticket dropped;
                while((dropped=waiting.poll())!=null) {
                    dropped.clear(); dropped.plan=SKIP;
                    inflight.decrementAndGet();
                }
                active.set(false);
            }
        }
    }
    private static float[] xyz = new float[0], normals = new float[0];
    private static int[] buckets = new int[0];
    private static char[] representatives = new char[0];
    private static boolean drawing;
    private IndexedMesh(){}

    static final class Plan {
        final int[] corners;
        final char[] pos, normal;
        Plan(int[] corners,char[] pos,char[] normal){
            this.corners=corners; this.pos=pos; this.normal=normal;
        }
        // Compare every shared position and normal by raw float bits. A
        // coincident corner count or skin name is never enough to reuse a plan.
        boolean matches(float[] data) {
            if(corners.length*8!=data.length)return false;
            for(int i=0,k=0;i<corners.length;i++,k+=8) {
                int tag=corners[i],p=pos[tag>>>16]<<3,n=normal[tag&65535]<<3;
                if((p!=k && (bits(data[k])!=bits(data[p]) || bits(data[k+1])!=bits(data[p+1]) ||
                            bits(data[k+2])!=bits(data[p+2]))) ||
                   (n!=k && (bits(data[k+5])!=bits(data[n+5]) || bits(data[k+6])!=bits(data[n+6]) ||
                            bits(data[k+7])!=bits(data[n+7]))))return false;
            }
            return true;
        }
    }
    private static int bits(float f){return Float.floatToRawIntBits(f);}
    // Equal raw components are interchangeable for this affine transform.
    // Keep position and normal identities independent to preserve hard edges
    // and pass every corner's untouched UV to the underlying consumer.
    private static char[] group(float[] data, int count, int component, int[] route) {
        final int tableSize = Integer.highestOneBit(count-1)<<2;
        final int mask = tableSize-1;
        if (buckets.length<tableSize) buckets=new int[tableSize];
        else Arrays.fill(buckets,0,tableSize,0);
        if (representatives.length<count) representatives=new char[count];
        int used=0;
        for(int i=0,o=component;i<count;i++,o+=8) {
            int x=bits(data[o]), y=bits(data[o+1]), z=bits(data[o+2]);
            int h=x*0x1f1f1f1f + Integer.rotateLeft(y,11) + Integer.rotateLeft(z,22);
            h=(h^(h>>>16))*0x9e3779b1;
            int k=(h^(h>>>15))&mask;
            int slot, probes=0;
            while(true) {
                slot=buckets[k]-1;
                if(slot<0) {
                    slot=used++;
                    representatives[slot]=(char)i;
                    buckets[k]=slot+1;
                    break;
                }
                int j=(representatives[slot]<<3)+component;
                if(bits(data[j])==x && bits(data[j+1])==y && bits(data[j+2])==z)break;
                if(++probes>64)return null;
                k=(k+1)&mask;
            }
            if(component==0) route[i]=slot<<16;
            else route[i]|=slot;
        }
        return Arrays.copyOf(representatives,used);
    }
    static Plan build(float[] data,int count) {
        int[] idx=new int[count];
        char[] pos=group(data,count,0,idx), normal=group(data,count,5,idx);
        if(pos==null || normal==null || pos.length+normal.length>count) return SKIP;
        return new Plan(idx,pos,normal);
    }
    private static void transform(float[] v, float[] m, Plan plan) {
        int np=plan.pos.length,nq=plan.normal.length;
        if(xyz.length < np*3) xyz=new float[Integer.highestOneBit(np*3)<<1];
        if(normals.length < nq*3) normals=new float[Integer.highestOneBit(nq*3)<<1];
        float[] result=xyz;
        for(int j=0,p=0;j<np;j++,p+=3) {
            int o=plan.pos[j]<<3;
            float x=v[o],y=v[o+1],z=v[o+2];
            result[p]  = m[0]*x + m[3]*y + m[6]*z + m[9];
            result[p+1]= m[1]*x + m[4]*y + m[7]*z + m[10];
            result[p+2]= m[2]*x + m[5]*y + m[8]*z + m[11];
        }
        result=normals;
        for(int j=0,p=0;j<nq;j++,p+=3) {
            int o=(plan.normal[j]<<3)+5;
            float a=v[o],b=v[o+1],c=v[o+2];
            float x=m[12]*a+m[15]*b+m[18]*c;
            float y=m[13]*a+m[16]*b+m[19]*c;
            float z=m[14]*a+m[17]*b+m[20]*c;
            float squared=x*x+y*y+z*z;
            if(squared>1e-12f && Math.abs(squared-1f)>1e-5f){
                float scale=(float)(1d/Math.sqrt(squared));
                x*=scale; y*=scale; z*=scale;
            }
            result[p]=x;result[p+1]=y;result[p+2]=z;
        }
    }
    private static void corner(VertexConsumer out,float[] data,float[] p,float[] n,int pair,int i,int color,int overlay,int light){
        int j=(pair>>>16)*3,k=(pair&65535)*3;
        out.addVertex(p[j],p[j+1],p[j+2],color,data[(i<<3)+3],data[(i<<3)+4],
            overlay,light,n[k],n[k+1],n[k+2]);
    }
    static void submit(VertexConsumer out,float[] data,float[] matrix,Plan plan,int light,int overlay,int color) {
        transform(data,matrix,plan);
        float[] p=xyz,n=normals;
        int[] idx=plan.corners;
        for(int i=0;i<idx.length;i++)corner(out,data,p,n,idx[i],i,color,overlay,light);
    }
    // Return the first remaining index in the stock loop. Returning zero
    // leaves all existing mixin and loader paths untouched.
    public static int begin(VertexConsumer out,float[] data,float[] packed,float[] mat,
                            int count,int light,int overlay,int color){
        if(OFF || !MeshPass.active || data!=packed || count<256 || count>65535 || (count&3)!=0
           || data==null || data.length!=count*8 || mat==null || mat.length!=21
           || !RenderSystem.isOnRenderThread() || drawing) return 0;
        Cache c=current;
        Ticket entry=c.plans.get(data);
        if(entry==null){request(c,data);return 0;}
        Plan plan=entry.plan;
        if(plan==null||plan==SKIP)return 0;
        drawing=true;
        try { submit(out,data,mat,plan,light,overlay,color); }
        finally { drawing=false; }
        return count;
    }
}
