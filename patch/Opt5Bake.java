package com.htl.taczaddon.lib.client;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonElement;
import com.google.gson.JsonPrimitive;

import java.lang.ref.WeakReference;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.atomic.AtomicReferenceArray;

/** Static, normalized, four-corner meshes from the 0.1.16 client only.
 * A shape key selects an algorithm. It never identifies vertex data.
 * Return null before changing the loader whenever the input is unsupported. */
public final class Opt5Bake {
    private static final boolean OFF = Boolean.getBoolean("htltacz.disableOpt5")
        || Boolean.getBoolean("htltacz.disableOpt4") || Boolean.getBoolean("htltacz.stockMesh");
    private static final boolean DISTINCT = Boolean.getBoolean("htltacz.uniqueMeshes")
        || Boolean.getBoolean("htltacz.uniqueBakes");
    private static final boolean FX_OFF = OFF || Boolean.getBoolean("htltacz.disableOpt6")
        || Boolean.getBoolean("htltacz.stockFxNumbers");
    static float fxNumber(JsonElement e) {
        return FX_OFF ? e.getAsFloat() : number(e);
    }
    private static final int SLOTS = 16384;
    static volatile Pool live = new Pool();
    private Opt5Bake() {}

    // No strong references to geometry, worlds, render buffers or JSON.
    // The scratch block is checked out exclusively, including on worker threads.
    static final class Pool {
        final AtomicReferenceArray<WeakReference<float[]>> lanes = new AtomicReferenceArray<>(SLOTS);
        final AtomicReference<float[]> free = new AtomicReference<>();
        float[] share(int component, float[] a) {
            int n = a.length;
            int h = n * 0x9e3779b1;
            for (int j=0; j<8; j++) {
                int i = j*(n-1)/7;
                h = Integer.rotateLeft(h ^ Float.floatToRawIntBits(a[i]), 11) * 0x85ebca6b;
            }
            int slot = (((h ^ (h >>> 16)) << 3) | component) & (SLOTS-1);
            int first = slot;
            for (int tries=0; tries<6; tries++, slot=(slot+8)&(SLOTS-1)) {
                WeakReference<float[]> old = lanes.get(slot);
                float[] v = old == null ? null : old.get();
                if (v == null) {
                    lanes.compareAndSet(slot, old, new WeakReference<>(a));
                    return a;
                }
                // Every input and result is finite. Arrays.equals also distinguishes signed zero.
                if (Arrays.equals(a, v)) return v;
            }
            lanes.set(first, new WeakReference<>(a));
            return a;
        }
    }

    public static void invalidate() { if (!OFF) live = new Pool(); }

    private static long append(long code,float v) {
        return code*1000003L+Integer.toUnsignedLong(Float.floatToRawIntBits(v));
    }
    private static final double[] DEN={1d,10d,100d,1000d,10000d,100000d,1000000d,10000000d,
                                      100000000d,1000000000d,10000000000d,100000000000d,1000000000000d};
    // Stock Gson represents decimal tokens lazily. Stay on its own path for
    // every other Number implementation, scientific notation or unusual input.
    // At most 14 digits: numerator and denominator are both exact binary64
    // integers and the quotient is always zero or a normal binary32 value.
    // If division rounded to the midpoint between adjacent floats, defer
    // to the original correctly rounded decimal reader to avoid double rounding.
    static float number(JsonElement e) {
        if (!(e instanceof JsonPrimitive p) || !p.isNumber()) return e.getAsFloat();
        Number n=p.getAsNumber();
        if (!n.getClass().getName().equals("com.google.gson.internal.LazilyParsedNumber"))
            return n.floatValue();
        String s=n.toString();
        int end=s.length();
        if (end<3 || end>15) return n.floatValue();
        boolean negative=s.charAt(0)=='-';
        int start=negative?1:0,point=-1;
        long x=0;
        for(int i=start;i<end;i++){
            char c=s.charAt(i);
            if (c>='0' && c<='9') x=x*10+(c-'0');
            else if(c=='.' && point<0) point=i;
            else return n.floatValue();
        }
        int scale=end-1-point;
        if (point<=start || scale<1 || scale>=DEN.length) return n.floatValue();
        double q=x/DEN[scale];
        if ((Double.doubleToRawLongBits(q)&0x1fffffffL)==0x10000000L) return n.floatValue();
        return (float)(negative?-q:q);
    }
    static boolean known(int faces,int p,int n,int t,float w,float h,float[] pivot) {
        if(pivot==null || pivot.length!=3 || !(w>0) || !(h>0) || !Float.isFinite(w) || !Float.isFinite(h)
                || faces<32 || faces>65536 || p<1 || n<1 || t<1 || p>262144 || n>262144 || t>262144)
            return false;
        long shape=((faces*1000003L+p)*1000003L+n)*1000003L+t;
        shape=append(append(shape,w),h);
        for(float f:pivot)shape=append(shape,f);
        return Opt5Shapes.contains(shape);
    }
    static float[][] share(Pool pool,float[][] a) {
        if(a!=null && !DISTINCT){
            for(int j=0;j<8;j++)a[j]=pool.share(j,a[j]);
        }
        return a;
    }
    public static float[][] bake(JsonObject mesh,float w,float h,float[] pivot) {
        if(!OFF && mesh!=null && Opt6Geometry.FAST){
            float[][] mapped=Opt13Mesh.consume(mesh,w,h,pivot);
            if(mapped!=null)return mapped;
        }
        if (OFF || mesh==null || pivot==null || pivot.length!=3 || !(w>0) || !(h>0)
            || !Float.isFinite(w) || !Float.isFinite(h) || mesh.has("htl_wing_v1")
            || mesh.size()!=5 || !mesh.has("normalized_uvs")) return null;
        try {
            if (!mesh.get("normalized_uvs").getAsBoolean()) return null;
            JsonArray faces=mesh.getAsJsonArray("polys");
            if (faces==null || faces.size()<32 || faces.size()>65536) return null;
            JsonArray vertices=mesh.getAsJsonArray("positions");
            JsonArray normals=mesh.getAsJsonArray("normals");
            JsonArray coords=mesh.getAsJsonArray("uvs");
            if (vertices==null || normals==null || coords==null) return null;
            int p=vertices.size(), n=normals.size(), t=coords.size();
            if (!known(faces.size(),p,n,t,w,h,pivot)) return null;

            int count=3*p+3*n+2*t;
            Pool pool=live;
            float[] temp=pool.free.getAndSet(null);
            if (temp==null || temp.length<count) temp=new float[count];
            try {
                float[][] a=decode(vertices,normals,coords,faces,pivot,temp);
                return share(pool,a);
            } finally {
                if (temp.length<=262144) pool.free.compareAndSet(null,temp);
            }
        } catch (RuntimeException unsupported) {
            return null;
        }
    }
    private static float[][] decode(JsonArray positions,JsonArray normals,JsonArray uv,
                                     JsonArray faces,float[] pivot,float[] data) {
        int np=positions.size(), nn=normals.size(), nt=uv.size();
        int beginN=np*3, beginT=beginN+nn*3;
        for (int i=0,j=0; i<np; i++,j+=3) {
            JsonArray v=positions.get(i).getAsJsonArray();
            if (v.size()!=3) return null;
            float x=(number(v.get(0))-pivot[0])/16f;
            float y=-(number(v.get(1))-pivot[1])/16f;
            float z=(number(v.get(2))-pivot[2])/16f;
            if (!(Float.isFinite(x) && Float.isFinite(y) && Float.isFinite(z))) return null;
            data[j]=x; data[j+1]=y; data[j+2]=z;
        }
        // The existing exported-normal tail normalizes per corner. Each source
        // normal can instead be normalized once, in precisely the same FP order.
        for (int i=0,j=beginN; i<nn; i++,j+=3) {
            JsonArray v=normals.get(i).getAsJsonArray();
            if (v.size()!=3) return null;
            float x=number(v.get(0)), y=number(v.get(1)), z=number(v.get(2));
            float q=x*x+y*y+z*z;
            if (!(q>1e-8f && Float.isFinite(q))) return null;
            float inv=(float)(1d/Math.sqrt(q));
            data[j]=-x*inv; data[j+1]=y*inv; data[j+2]=-z*inv;
        }
        for (int i=0,j=beginT; i<nt; i++,j+=2) {
            JsonArray v=uv.get(i).getAsJsonArray();
            if (v.size()!=2) return null;
            float s=number(v.get(0)), t=1f-number(v.get(1));
            if (!Float.isFinite(s) || !Float.isFinite(t)) return null;
            data[j]=s; data[j+1]=t;
        }
        int count=faces.size()<<2;
        float[][] result=new float[8][count];
        float[] x=result[0],y=result[1],z=result[2],nx=result[3],ny=result[4],nz=result[5],
                u=result[6],v=result[7];
        for (int i=0,o=0; i<faces.size(); i++) {
            JsonArray face=faces.get(i).getAsJsonArray();
            if (face.size()!=4) return null;
            for (int k=0;k<4;k++,o++) {
                JsonArray corner=face.get(k).getAsJsonArray();
                if (corner.size()!=3) return null;
                int a=corner.get(0).getAsInt(), b=corner.get(1).getAsInt(), c=corner.get(2).getAsInt();
                if (a<0 || a>=np || b<0 || b>=nn || c<0 || c>=nt) return null;
                int pos=3*a, normal=beginN+3*b, st=beginT+2*c;
                x[o]=data[pos]; y[o]=data[pos+1]; z[o]=data[pos+2];
                nx[o]=data[normal]; ny[o]=data[normal+1]; nz[o]=data[normal+2];
                u[o]=data[st]; v[o]=data[st+1];
            }
        }
        return result;
    }
}
