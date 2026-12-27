package com.htl.taczaddon.lib.client;

import com.google.gson.*;
import java.io.*;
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
        try {return spec.read(input);} catch(IOException e) {throw new JsonIOException(e);}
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
            try {return assemble(data);} catch(RuntimeException unsupported) {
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
    private JsonElement assemble(char[] data) {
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
        JsonArray bones=result.getAsJsonObject().getAsJsonArray("minecraft:geometry")
            .get(0).getAsJsonObject().getAsJsonArray("bones");
        JsonPrimitive[] pool=new JsonPrimitive[indexLimit];
        int k=0;
        for(JsonElement value:bones){
            JsonObject bone=value.getAsJsonObject();
            if(!bone.has("poly_mesh"))continue;
            JsonObject mesh=bone.getAsJsonObject("poly_mesh");
            for(int part=0;part<4;part++,k+=3){
                int field=segments[k+2]&3, count=segments[k+2]>>>2;
                String name=NAMES[field];
                if(mesh.getAsJsonArray(name).size()!=0)throw new IllegalStateException();
                mesh.add(name,field==0 ? faces(data,pool,segments[k],segments[k+1],count)
                    : vectors(data,segments[k],segments[k+1],count,field==3?2:3));
            }
        }
        if(k!=segments.length)throw new IllegalStateException();
        return result;
    }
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
        @Override public float floatValue(){
            double d=doubleValue();
            // A binary64 midpoint can produce double rounding. Defer to the JDK.
            if((Double.doubleToRawLongBits(d)&0x1fffffffL)==0x10000000L)
                return Float.parseFloat(toString());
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
    private static JsonArray vectors(char[] source,int start,int end,int count,int width) {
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
                char c;
                while((c=source[p])>=48&&c<=57 || c=='.'){
                    if(c=='.')dot=p;
                    else value=value*10+c-'0';
                    p++;
                }
                if(c=='e'||c=='E' || dot<0 || p-first>15 || p-dot>13){
                    while(p<end && source[p]!=',' && source[p]!=']')p++;
                    row.add(JsonParser.parseString(new String(source,first,p-first)));
                }else{
                    int scale=p-1-dot;
                    if(scale<1)throw new IllegalStateException();
                    row.add(new Decimal(value,neg?-scale:scale));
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
                    int index=0,first=p;
                    while(p<end && source[p]>='0' && source[p]<='9')index=index*10+(source[p++]-'0');
                    if(first==p || p>=end || source[p++]!=(axis==2?']':','))throw new IllegalStateException();
                    JsonPrimitive token=pool[index];
                    if(token==null)pool[index]=token=new JsonPrimitive(index);
                    indices.add(token);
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
}
