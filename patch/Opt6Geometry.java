package com.htl.taczaddon.lib.client;

import com.google.gson.*;
import com.tacz.guns.resource.manager.LazyJsonDataManager;
import com.tacz.guns.client.resource.ClientAssetsManager;
import com.tacz.guns.client.resource.pojo.model.BedrockModelPOJO;
import com.tacz.guns.client.resource.pojo.model.GeometryModelNew;
import com.tacz.guns.client.resource.pojo.model.BonesItem;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import net.minecraft.resources.ResourceLocation;

/** Build an ordinary Gson tree with sized arrays and compact numeric tokens.
 * Only byte-identical ASCII model assets listed at build time are eligible. */
public final class Opt6Geometry {
    private static final String[] NAMES={"polys","positions","normals","uvs"};
    private static final boolean OFF = Boolean.getBoolean("htltacz.disableOpt6")
        || Boolean.getBoolean("htltacz.disableOpt5") || Boolean.getBoolean("htltacz.disableOpt4")
        || Boolean.getBoolean("htltacz.stockModelJson");
    private static final boolean COMPACT = !Boolean.getBoolean("htltacz.disableOpt8")
        && !Boolean.getBoolean("htltacz.disableOpt7") && !Boolean.getBoolean("htltacz.wideModelText");
    private static final boolean ANIMATION = !Boolean.getBoolean("htltacz.stockAnimationJson");
    static final boolean FAST=COMPACT && !OFF
        && !Boolean.getBoolean("htltacz.disableOpt12") && !Boolean.getBoolean("htltacz.disableOpt11")
        && !Boolean.getBoolean("htltacz.disableOpt10") && !Boolean.getBoolean("htltacz.disableOpt9");
    private static final boolean METADATA=FAST && !Boolean.getBoolean("htltacz.disableOpt13")
        && !Boolean.getBoolean("htltacz.stockLazyJson");
    // Resolve known shot classes once on TaCZ's existing preload worker.
    // Loading is optional and does not execute the classes' initializers.
    private static final java.util.concurrent.atomic.AtomicBoolean NEED_SHOT_CLASSES =
        new java.util.concurrent.atomic.AtomicBoolean(!Boolean.getBoolean("htltacz.disableOpt10")
            && !Boolean.getBoolean("htltacz.disableOpt9"));
    private static void prepareShotClasses() {
        if(!NEED_SHOT_CLASSES.get() ||
                !"tacz-client-asset-preload".equals(Thread.currentThread().getName()) ||
                !NEED_SHOT_CLASSES.compareAndSet(true,false))return;
        ClassLoader loader=Opt6Geometry.class.getClassLoader();
        for(String name:new String[]{
            "com.tacz.guns.client.particle.MuzzleParticleManager$MuzzleAttachmentEffect",
            "com.tacz.guns.client.particle.MuzzleParticleManager$MuzzleShot",
            "com.tacz.guns.resource.pojo.data.SmokeDirectionData",
            "com.tacz.guns.client.particle.MuzzleParticleManager$PendingShoot",
            "com.htl.taczaddon.lib.client.SustainedFire$Pulse",
            "com.htl.taczaddon.lib.client.CarAds$Trigger",
            "com.htl.taczaddon.recoil.ApexRecoil$Pulse",
            "com.github.mcmodderanchor.simplebedrockmodel.v1.particle.data.component.lifetime.EmitterLifetimeOnce$Runtime",
            "com.github.mcmodderanchor.simplebedrockmodel.v1.particle.data.component.rate.EmitterRateInstant$Runtime",
            "com.github.mcmodderanchor.simplebedrockmodel.v1.particle.data.component.EmitterLifetimeEvents",
            "com.github.mcmodderanchor.simplebedrockmodel.v1.particle.data.component.ParticleExpireIfInBlocks",
            "com.github.mcmodderanchor.simplebedrockmodel.v1.particle.data.component.ParticleExpireIfNotInBlocks",
            "com.github.mcmodderanchor.simplebedrockmodel.v1.particle.world.MolangWorldParticleRenderType",
            "com.github.mcmodderanchor.simplebedrockmodel.v1.particle.render.ParticleRenderer",
            "com.github.mcmodderanchor.simplebedrockmodel.v1.particle.render.ParticleRenderer$1",
            "com.github.mcmodderanchor.simplebedrockmodel.v1.particle.render.BillboardHelper",
            "com.github.mcmodderanchor.simplebedrockmodel.v1.particle.render.BillboardTransforms",
            "com.github.mcmodderanchor.simplebedrockmodel.v1.particle.render.BillboardHelper$1",
            "com.tacz.guns.client.particle.AmmoParticleSpawner",
            "com.github.mcmodderanchor.simplebedrockmodel.v1.particle.world.MolangWorldParticleRenderType$1",
            "com.github.mcmodderanchor.simplebedrockmodel.v1.particle.world.SnowStormParticle$1",
            "com.htl.taczaddon.lib.client.CarAds$EarlyShot",
            "com.htl.taczaddon.lib.client.ArsenalShotClock$Pending"
        }) {
            try {Class.forName(name,false,loader);}
            catch(ClassNotFoundException | LinkageError | RuntimeException unavailable){
                // Optional optimization. Do not replace the normal runtime path.
            }
        }
    }

    private final int size, indexLimit;
    private final String checksum;
    private final int[] segments;

    Opt6Geometry(int size, String checksum, int indexLimit, int[] segments) {
        this.size=size; this.checksum=checksum; this.indexLimit=indexLimit; this.segments=segments;
    }
    public static JsonElement parse(Reader input, ResourceLocation id) {
        if (OFF || id==null || !"htl_arms".equals(id.getNamespace()))
            return JsonParser.parseReader(input);
        Opt6Geometry spec=Opt6Files.lookup(id.getPath());
        if (spec==null) return JsonParser.parseReader(input);
        try {return COMPACT ? spec.ascii(input,null,false,null) : spec.read(input);} catch(IOException e) {throw new JsonIOException(e);}
    }
    // This overload is paired with Opt13Mesh.construct at one checked call site.
    // No partial tree is returned through the general-purpose JSON entry points.
    public static Opt13Mesh parse(Reader reader,ResourceLocation id,Class<?> meshClass) {
        Opt13Mesh batch=new Opt13Mesh();
        Opt6Geometry spec=id!=null && "htl_arms".equals(id.getNamespace()) && Opt13Mesh.supports(meshClass)
            ? Opt6Files.lookup(id.getPath()) : null;
        try {
            JsonElement tree=spec==null ? parse(reader,id) : spec.ascii(reader,null,false,batch);
            batch.root=tree.getAsJsonObject();
            return batch;
        } catch(IOException e){throw new JsonIOException(e);}
    }

    // TaCZ also reads these files via its lazy resource manager. Only replace
    // the built-in JsonElement adapter for a verified Arsenal model or animation.
    // Preserve GsonHelper's own leniency, EOF handling and errors on fallback.
    public static Object lazy(Gson gson,Reader input,Class<?> type,boolean lenient,ResourceLocation id)
            throws IOException {
        return lazy(gson,input,type,lenient,id,null,null);
    }
    // TaCZ deserializes BedrockModelPOJO using its stock reflective adapter.
    // It does not bind the four numeric arrays consumed by the separate mesh loader.
    private static boolean metadata(Gson gson,Object owner,Class<?> target) {
        if(!METADATA || owner==null || target==null)return false;
        try {
            if(target!=BedrockModelPOJO.class || owner.getClass()!=LazyJsonDataManager.class ||
                    gson!=ClientAssetsManager.GSON)return false;
            return stock(gson,target,3) && stock(gson,GeometryModelNew.class,2)
                && stock(gson,BonesItem.class,6);
        } catch (RuntimeException | LinkageError unsupported) {
            return false;
        }
    }
    private static boolean stock(Gson gson,Class<?> type,int fields) {
        if(type.getSuperclass()!=Object.class || type.getDeclaredFields().length!=fields)return false;
        return gson.getAdapter(type).getClass().getName().startsWith(
            "com.google.gson.internal.bind.ReflectiveTypeAdapterFactory$");
    }
    public static Object lazy(Gson gson,Reader input,Class<?> type,boolean lenient,ResourceLocation id,
                              Object owner,Class<?> target) throws IOException {
        if (OFF || !COMPACT || gson==null || type!=JsonElement.class || !lenient || id==null ||
                !"htl_arms".equals(id.getNamespace()))
            return net.minecraft.util.GsonHelper.fromJson(gson,input,type,lenient);
        String path=id.getPath();
        Opt6Geometry spec=Opt6Files.lookup(path);
        if(spec==null && ANIMATION && path.startsWith("animations/"))spec=Opt6Files.animation(path);
        if(spec==null)return net.minecraft.util.GsonHelper.fromJson(gson,input,type,lenient);
        return spec.ascii(input,gson,spec.segments!=null && metadata(gson,owner,target),null);
    }
    private static JsonElement replay(Gson gson,Reader data) {
        return gson==null ? JsonParser.parseReader(data)
            : net.minecraft.util.GsonHelper.fromJson(gson,data,JsonElement.class,true);
    }

    private JsonElement ascii(Reader source,Gson fallback,boolean metadataOnly,Opt13Mesh batch) throws IOException {
        // A loaded resource may be replaced by a custom resource. Buffer ASCII
        // characters compactly and replay all consumed input on any mismatch.
        byte[] data=new byte[size];
        char[] scratch=new char[8192];
        int length=0;
        while(length<size) {
            int n=source.read(scratch,0,Math.min(scratch.length,size-length));
            if(n<=0)return replay(fallback,new AsciiReplay(data,length,scratch,0,n<0?Reader.nullReader():source));
            for(int j=0;j<n;j++) {
                if(scratch[j]>127)return replay(fallback,new AsciiReplay(data,length,scratch,n,source));
                data[length+j]=(byte)scratch[j];
            }
            length+=n;
        }
        int extra=source.read(scratch,0,1);
        // The byte[] overload is specialized from the char[] decoder by build.py.
        if(extra<0 && verified(data)) {
            try {
                if(batch!=null){batch.data=data;batch.sections=segments;}
                JsonElement result=segments==null ? Opt9Animation.read(data) : assemble(data,metadataOnly,batch);
                if(fallback==null && segments!=null)prepareShotClasses();
                return result;
            } catch(RuntimeException unsupported) {
                // A different Gson implementation may reject a sized shape.
            }
        }
        if(batch!=null)batch.clear();
        return replay(fallback,new AsciiReplay(data,length,scratch,Math.max(extra,0),extra<0?Reader.nullReader():source));
    }
    private boolean verified(byte[] data) {
        try {
            byte[] digest=MessageDigest.getInstance("SHA-256").digest(data);
            return checksum.equals(HexFormat.of().formatHex(digest));
        } catch(NoSuchAlgorithmException unavailable){return false;}
    }
    private JsonElement read(Reader source) throws IOException {
        // Read at most the approved size plus one character. If a pack overrides
        // the model, replay every consumed character and continue with Gson.
        char[] data=new char[size+1];
        int length=0;
        while(length<data.length) {
            int n=source.read(data,length,data.length-length);
            if(n<0)break;
            if(n==0)return JsonParser.parseReader(new Replay(data,length,source));
            length+=n;
        }
        if(length>size)return JsonParser.parseReader(new Replay(data,length,source));
        if(length==size && verified(data)) {
            try {return assemble(data,false,null);} catch(RuntimeException unsupported) {
                // A different Gson implementation may reject a sized shape.
            }
        }
        return JsonParser.parseReader(new CharArrayReader(data,0,length));
    }
    private boolean verified(char[] data) {
        MessageDigest hash;
        try {hash=MessageDigest.getInstance("SHA-256");}
        catch(NoSuchAlgorithmException unavailable){return false;}
        byte[] block=new byte[16384];
        for(int pos=0;pos<size;pos+=block.length) {
            int length=Math.min(size-pos,block.length);
            for(int j=0;j<length;j++){
                char c=data[pos+j];
                if(c>127)return false;
                block[j]=(byte)c;
            }
            hash.update(block,0,length);
        }
        return checksum.equals(HexFormat.of().formatHex(hash.digest()));
    }
    // These are immutable integer leaves only. The catalog bounds the table.
    // It is initialized on demand at the first approved geometry read.
    private static final class Indices {
        static final JsonPrimitive[] TOKENS=create();
        private static JsonPrimitive[] create(){
            JsonPrimitive[] all=new JsonPrimitive[Opt6Files.INDEX_LIMIT];
            for(int i=0;i<all.length;i++)all[i]=new JsonPrimitive(i);
            return all;
        }
    }

    // Never retain a reader, JSON container or model in a shared cache.
    // The decoder admits at most 14 digits and 1..12 fractional digits.
    static final class Values {
        private final JsonPrimitive[] tokens;
        private final long[] keys;
        private final int shift;
        Values(int bits) {
            tokens=new JsonPrimitive[1<<bits];
            keys=new long[1<<bits];
            shift=64-bits;
        }
        JsonPrimitive decimal(long magnitude,int signedScale) {
            // The key is nonzero, injective, and distinguishes -0.0 and 0.00.
            // A bucket collision only replaces the old immutable leaf.
            long key=(magnitude<<5)|(signedScale+13);
            int k=(int)((key*0x9e3779b97f4a7c15L)>>>shift);
            if(keys[k]==key)return tokens[k];
            keys[k]=key;
            return tokens[k]=new JsonPrimitive(new Decimal(magnitude,signedScale));
        }
    }
    static void restore(JsonObject mesh,byte[] data,int[] spans,int k) {
        Values values=new Values(12);
        for(int end=k+12;k<end;k+=3){
            int field=spans[k+2]&3,count=spans[k+2]>>>2;
            mesh.add(NAMES[field],field==0
                ? faces(data,Indices.TOKENS,spans[k],spans[k+1],count)
                : vectors(data,values,spans[k],spans[k+1],count,field==3?2:3));
        }
    }

    // BEGIN MODEL HEADER
    private JsonElement assemble(char[] data,boolean metadataOnly,Opt13Mesh batch) {
        int remaining=size;
        for(int i=0;i<segments.length;i+=3)remaining-=segments[i+1]-segments[i]-2;
        char[] skeleton=new char[remaining];
        int dst=0,src=0;
        for(int i=0;i<segments.length;i+=3){
            int len=segments[i]-src;
            System.arraycopy(data,src,skeleton,dst,len);
            dst+=len;skeleton[dst++]='[';skeleton[dst++]=']';
            src=segments[i+1];
        }
        System.arraycopy(data,src,skeleton,dst,size-src);
        JsonElement result=JsonParser.parseReader(new CharArrayReader(skeleton));
        // Reuse the existing header only for the POJO sink. Regular Gson reads,
        // the renderer and unverifiable resources retain their full arrays.
        if(metadataOnly)return result;
        JsonArray bones=result.getAsJsonObject().getAsJsonArray("minecraft:geometry")
            .get(0).getAsJsonObject().getAsJsonArray("bones");
        JsonPrimitive[] pool=FAST ? Indices.TOKENS : new JsonPrimitive[indexLimit];
        Values values=FAST ? new Values(12) : null;
        int k=0;
        for(JsonElement value:bones){
            JsonObject bone=value.getAsJsonObject();
            if(!bone.has("poly_mesh"))continue;
            JsonObject mesh=bone.getAsJsonObject("poly_mesh");
            if(batch!=null && batch.defer(mesh,k)){k+=12;continue;}
            for(int part=0;part<4;part++,k+=3){
                int field=segments[k+2]&3, count=segments[k+2]>>>2;
                String name=NAMES[field];
                if(mesh.getAsJsonArray(name).size()!=0)throw new IllegalStateException();
                mesh.add(name,field==0 ? faces(data,pool,segments[k],segments[k+1],count)
                    : vectors(data,values,segments[k],segments[k+1],count,field==3?2:3));
            }
        }
        if(k!=segments.length)throw new IllegalStateException();
        return result;
    }
    // END MODEL HEADER
    // Decimal text in this catalog has at most 11 characters. Preserve its
    // exact scale, trailing zeros and sign, including negative zero. Do not
    // allocate a separate String plus byte[] for every coordinate.
    static final class Decimal extends Number {
        private static final long serialVersionUID=1L;
        private static final long[] POW10={1,10,100,1000,10000,100000,1000000,10000000,
            100000000,1000000000,10000000000L,100000000000L,1000000000000L};
        final long value;
        final int scale;
        Decimal(long magnitude,int signedScale){value=magnitude;scale=signedScale;}
        @Override public double doubleValue(){
            double d=(double)value/POW10[Math.abs(scale)];
            return scale<0?-d:d;
        }
        @Override public float floatValue(){return asFloat(value,scale);}
        static float asFloat(long value,int scale){
            double d=(double)value/POW10[Math.abs(scale)];
            if(scale<0)d=-d;
            // A binary64 midpoint can produce double rounding. Defer to the JDK.
            if((Double.doubleToRawLongBits(d)&0x1fffffffL)==0x10000000L)
                return Float.parseFloat(new Decimal(value,scale).toString());
            return (float)d;
        }
        @Override public long longValue(){return (scale<0?-value:value)/POW10[Math.abs(scale)];}
        @Override public int intValue(){return (int)longValue();}
        @Override public String toString(){
            String digits=Long.toString(value), sign=scale<0?"-":"";
            int cut=digits.length()-Math.abs(scale);
            return cut<=0?sign+"0."+"0".repeat(-cut)+digits
                :sign+digits.substring(0,cut)+"."+digits.substring(cut);
        }
    }
    // BEGIN MODEL ARRAYS
    private static JsonArray vectors(char[] source,Values values,int start,int end,int count,int width) {
        JsonArray array=new JsonArray(count);
        int p=start+1;
        for(int i=0;i<count;i++){
            if(source[p++]!='[')throw new IllegalStateException();
            JsonArray row=new JsonArray(width);
            for(int axis=0;axis<width;axis++){
                int first=p, dot=-1;
                boolean neg=source[p]=='-';
                if(neg)p++;
                long value=0;
                int c;
                if(FAST){
                    value=source[p++]-'0';
                    while((c=source[p])>='0' && c<='9'){
                        value=value*10+(c-'0');
                        p++;
                    }
                    if(c=='.'){
                        dot=p++;
                        // In verified vector arrays, non-digits are brackets, signs,
                        // exponents or separators, all outside the 0x3x ASCII block.
                        int u=source[p]-'0', v=source[p+1]-'0', w=source[p+2]-'0', x=source[p+3]-'0';
                        if(((u|v|w|x)&~15)==0){
                            value=value*10000+u*1000+v*100+w*10+x;
                            p+=4;
                        }
                        while((c=source[p])>='0' && c<='9'){
                            value=value*10+(c-'0');
                            p++;
                        }
                    }
                }else{
                    while((c=source[p])>=48&&c<=57 || c=='.'){
                        if(c=='.')dot=p;
                        else value=value*10+c-'0';
                        p++;
                    }
                }
                if(c=='e'||c=='E' || dot<0 || p-first>15 || p-dot>13){
                    while(p<end && source[p]!=',' && source[p]!=']')p++;
                    row.add(JsonParser.parseString(new String(source,first,p-first)));
                }else{
                    int scale=p-1-dot;
                    if(scale<1)throw new IllegalStateException();
                    if(FAST)row.add(values.decimal(value,neg?-scale:scale));
                    else row.add(new Decimal(value,neg?-scale:scale));
                }
                if(source[p++]!=(axis+1==width?']':','))throw new IllegalStateException();
            }
            array.add(row);
            if(i+1<count && source[p++]!=',')throw new IllegalStateException();
        }
        if(p!=end-1 || source[p]!=']')throw new IllegalStateException();
        return array;
    }
    private static JsonArray faces(char[] source, JsonPrimitive[] pool, int start,int end,int count) {
        JsonArray list=new JsonArray(count);
        int p=start+1;
        for(int i=0;i<count;i++){
            if(source[p++]!='[')throw new IllegalStateException();
            JsonArray face=new JsonArray(4);
            for(int corner=0;corner<4;corner++){
                if(source[p++]!='[')throw new IllegalStateException();
                JsonArray indices=new JsonArray(3);
                for(int axis=0;axis<3;axis++){
                    if(FAST){
                        int index=source[p++]-'0', c;
                        while((c=source[p])>='0' && c<='9'){
                            index=index*10+(c-'0');
                            p++;
                        }
                        if(source[p++]!=(axis==2?']':','))throw new IllegalStateException();
                        indices.add(pool[index]);
                    }else{
                        int index=0,first=p;
                        while(p<end && source[p]>='0' && source[p]<='9')index=index*10+(source[p++]-'0');
                        if(first==p || p>=end || source[p++]!=(axis==2?']':','))throw new IllegalStateException();
                        JsonPrimitive token=pool[index];
                        if(token==null)pool[index]=token=new JsonPrimitive(index);
                        indices.add(token);
                    }
                }
                face.add(indices);
                if(source[p++]!=(corner==3?']':','))throw new IllegalStateException();
            }
            list.add(face);
            if(i+1<count && source[p++]!=',')throw new IllegalStateException();
        }
        if(p!=end-1 || source[p]!=']')throw new IllegalStateException();
        return list;
    }
    // END MODEL ARRAYS
    static final class Replay extends Reader {
        final char[] prefix;
        final int count;
        final Reader rest;
        int position;
        Replay(char[] prefix,int count,Reader rest){this.prefix=prefix;this.count=count;this.rest=rest;}
        @Override public int read(char[] target,int offset,int length)throws IOException{
            if(position==count)return rest.read(target,offset,length);
            int n=Math.min(length,count-position);
            System.arraycopy(prefix,position,target,offset,n);position+=n;return n;
        }
        @Override public void close()throws IOException{rest.close();}
    }
    static final class AsciiReplay extends Reader {
        private final byte[] prefix;
        private final int count;
        private final char[] last;
        private final int used;
        private final Reader rest;
        private int position, offset;
        AsciiReplay(byte[] prefix,int count,char[] last,int used,Reader rest) {
            this.prefix=prefix;this.count=count;this.last=last;this.used=used;this.rest=rest;
        }
        @Override public int read(char[] target,int start,int length)throws IOException{
            if(position<count) {
                int n=Math.min(length,count-position);
                for(int i=0;i<n;i++)target[start+i]=(char)prefix[position+i];
                position+=n;return n;
            }
            if(offset<used) {
                int n=Math.min(length,used-offset);
                System.arraycopy(last,offset,target,start,n);
                offset+=n;return n;
            }
            return rest.read(target,start,length);
        }
        @Override public void close()throws IOException{rest.close();}
    }
}
