package com.htl.taczaddon.lib.client;

import com.example.taczmeshloader.api.IPolyMeshBone;
import com.example.taczmeshloader.core.PolyMeshModel;
import com.google.gson.JsonObject;
import java.nio.charset.StandardCharsets;
import java.util.IdentityHashMap;

/**
 * One verified loadPolyMesh -> PolyMeshModel constructor. No data survives
 * on a thread after construction. Unknown and dynamic meshes use real arrays.
 */
public final class Opt13Mesh {
    private static final ThreadLocal<Opt13Mesh> CURRENT=new ThreadLocal<>();
    private static final boolean ENABLED=Opt6Geometry.FAST
        && !Boolean.getBoolean("htltacz.disableOpt13") && !Boolean.getBoolean("htltacz.stockMesh")
        && !Boolean.getBoolean("htltacz.fullMeshJson");
    private final IdentityHashMap<JsonObject,Integer> offsets=new IdentityHashMap<>();
    JsonObject root;
    byte[] data;
    int[] sections;
    private int pos;

    Opt13Mesh() {}

    static boolean supports(Class<?> mesh) {
        if(!ENABLED || mesh==null || !"com.example.taczmeshloader.core.PolyMesh".equals(mesh.getName()))
            return false;
        try {
            // Only present when the known constructor passed the layout checks.
            var f=mesh.getDeclaredField("htl$opt13Direct");
            return f.isSynthetic() && f.getType()==boolean.class && java.lang.reflect.Modifier.isStatic(f.getModifiers());
        } catch(ReflectiveOperationException | SecurityException | LinkageError absent) {
            return false;
        }
    }

    boolean defer(JsonObject mesh,int k) {
        if(mesh.size()!=5 || mesh.has("htl_wing_v1") || !mesh.has("normalized_uvs")
                || !mesh.get("normalized_uvs").getAsBoolean())return false;
        for(int j=k;j<k+12;j+=3)if((sections[j+2]&3)==0) {
            if((sections[j+2]>>>2)<32)return false;
            offsets.put(mesh,k);
            return true;
        }
        return false;
    }

    public static PolyMeshModel construct(IPolyMeshBone bone,Opt13Mesh batch) {
        if(batch.offsets.isEmpty()){
            // Unknown assets have a complete JSON tree and no delayed work.
            try {return new PolyMeshModel(bone,batch.root);}
            finally {batch.clear();}
        }
        Opt13Mesh prior=CURRENT.get();
        CURRENT.set(batch);
        try {
            return new PolyMeshModel(bone,batch.root);
        } finally {
            if(prior==null)CURRENT.remove();else CURRENT.set(prior);
            batch.clear();
        }
    }

    void clear() {
        offsets.clear();
        data=null;
        sections=null;
        root=null;
    }

    static float[][] consume(JsonObject mesh,float w,float h,float[] pivot) {
        if(!ENABLED)return null;
        Opt13Mesh batch=CURRENT.get();
        if(batch==null)return null;
        Integer off=batch.offsets.remove(mesh);
        if(off==null)return null;
        try {
            float[][] result=batch.bake(off,w,h,pivot);
            if(result!=null)return result;
        } catch(RuntimeException unexpected) {
            // Recreate all four arrays before handing the object to the old path.
        }
        Opt6Geometry.restore(mesh,batch.data,batch.sections,off);
        return null;
    }

    private int section(int k,int wanted) {
        for(int j=k;j<k+12;j+=3)if((sections[j+2]&3)==wanted)return j;
        throw new IllegalStateException();
    }

    private float number() {
        byte[] s=data;
        int start=pos,i=start,c;
        boolean minus=s[i]=='-';
        if(minus)i++;
        long v=0;
        while((c=s[i])>='0' && c<='9'){v=v*10+(c-'0');i++;}
        int scale=0;
        if(c=='.'){
            int dot=i++;
            while((c=s[i])>='0' && c<='9'){v=v*10+(c-'0');i++;}
            scale=i-1-dot;
        }
        if(c=='e'||c=='E'||scale<1||scale>12||i-start>15) {
            while(s[i]!=','&&s[i]!=']')i++;
            pos=i;
            return Float.parseFloat(new String(s,start,i-start,StandardCharsets.US_ASCII));
        }
        pos=i;
        return Opt6Geometry.Decimal.asFloat(v,minus?-scale:scale);
    }

    private int index(int limit,int delimiter) {
        int p=pos,n=0,c;
        while((c=data[p])>='0' && c<='9'){
            n=n*10+(c-'0');
            p++;
        }
        if(p==pos || c!=delimiter || n<0 || n>=limit)throw new IllegalStateException();
        pos=p+1;
        return n;
    }

    private void expect(int token) {
        if(data[pos++]!=token)throw new IllegalStateException();
    }

    private void vectors(int off,int width,float[] out,int dst) {
        int count=sections[off+2]>>>2;
        pos=sections[off];
        expect('[');
        for(int i=0;i<count;i++){
            if(i>0)expect(',');
            expect('[');
            out[dst++]=number();
            expect(',');
            out[dst++]=number();
            if(width==3){
                expect(',');
                out[dst++]=number();
            }
            expect(']');
        }
        expect(']');
        if(pos!=sections[off+1])throw new IllegalStateException();
    }

    private float[][] bake(int k,float w,float h,float[] pivot) {
        int faces=section(k,0),positions=section(k,1),normals=section(k,2),uv=section(k,3);
        int nf=sections[faces+2]>>>2, np=sections[positions+2]>>>2;
        int nn=sections[normals+2]>>>2, nt=sections[uv+2]>>>2;
        if(!Opt5Bake.known(nf,np,nn,nt,w,h,pivot))return null;
        int n0=3*np, t0=n0+3*nn, count=t0+2*nt;
        var pool=Opt5Bake.live;
        float[] tmp=pool.free.getAndSet(null);
        if(tmp==null || tmp.length<count)tmp=new float[count];
        try {
            vectors(positions,3,tmp,0);
            vectors(normals,3,tmp,n0);
            vectors(uv,2,tmp,t0);
            // Same operations and order as the verified static bake.
            for(int i=0;i<n0;i+=3){
                tmp[i]=(tmp[i]-pivot[0])/16f;
                tmp[i+1]=-(tmp[i+1]-pivot[1])/16f;
                tmp[i+2]=(tmp[i+2]-pivot[2])/16f;
            }
            for(int i=n0;i<t0;i+=3){
                float x=tmp[i],y=tmp[i+1],z=tmp[i+2],sq=x*x+y*y+z*z;
                if(!(sq>1e-8f && Float.isFinite(sq)))return null;
                float inv=(float)(1d/Math.sqrt(sq));
                tmp[i]=-x*inv; tmp[i+1]=y*inv; tmp[i+2]=-z*inv;
            }
            for(int i=t0+1;i<count;i+=2)tmp[i]=1f-tmp[i];
            for(int i=0;i<count;i++)if(!Float.isFinite(tmp[i]))return null;
            float[][] a=new float[8][nf*4];
            pos=sections[faces];
            expect('[');
            for(int i=0,o=0;i<nf;i++){
                if(i>0)expect(',');
                expect('[');
                for(int j=0;j<4;j++,o++){
                    if(j>0)expect(',');
                    expect('[');
                    int p=index(np,',')*3;
                    int n=n0+index(nn,',')*3;
                    int t=t0+index(nt,']')*2;
                    a[0][o]=tmp[p]; a[1][o]=tmp[p+1]; a[2][o]=tmp[p+2];
                    a[3][o]=tmp[n]; a[4][o]=tmp[n+1]; a[5][o]=tmp[n+2];
                    a[6][o]=tmp[t]; a[7][o]=tmp[t+1];
                }
                expect(']');
            }
            expect(']');
            if(pos!=sections[faces+1])return null;
            return Opt5Bake.share(pool,a);
        } finally {
            if(tmp.length<=262144)pool.free.compareAndSet(null,tmp);
        }
    }
}
