package com.htl.taczaddon.lib.client;

import com.google.gson.*;
import java.nio.charset.StandardCharsets;

/** Restricted to byte-for-byte verified Arsenal animation files. The build
 * checks for plain ASCII keys and strings. No per-frame state is cached. */
final class Opt9Animation {
    private final byte[] source;
    private final String[] labels = new String[2048];
    private int at;

    private Opt9Animation(byte[] source) {this.source=source;}
    static JsonElement read(byte[] source) {
        Opt9Animation a=new Opt9Animation(source);
        JsonElement root=a.value(0);
        a.space();
        if(a.at!=source.length || !root.isJsonObject())throw new IllegalStateException();
        return root;
    }
    private void space(){
        int p=at;
        while(p<source.length && source[p]<=32)p++;
        at=p;
    }
    private void expect(int c){
        space();
        if(source[at++]!=c)throw new IllegalStateException();
    }
    private JsonElement value(int depth){
        if(depth>64)throw new IllegalStateException();
        space();
        return switch(source[at]){
            case '{' -> object(depth+1);
            case '[' -> array(depth+1);
            case '"' -> new JsonPrimitive(text());
            case 't' -> {literal("true");yield new JsonPrimitive(true);}
            case 'f' -> {literal("false");yield new JsonPrimitive(false);}
            case 'n' -> {literal("null");yield JsonNull.INSTANCE;}
            default -> number();
        };
    }
    private void literal(String token) {
        for(int i=0;i<token.length();i++)if(source[at++]!=token.charAt(i))throw new IllegalStateException();
    }
    private JsonObject object(int depth) {
        at++;space();
        JsonObject o=new JsonObject();
        if(source[at]=='}'){at++;return o;}
        while(true){
            String name=text();
            expect(':');
            o.add(name,value(depth));
            space();
            int separator=source[at++];
            if(separator=='}')return o;
            if(separator!=',')throw new IllegalStateException();
            space();
        }
    }
    private JsonArray array(int depth){
        at++;space();
        JsonArray a=new JsonArray(3);
        if(source[at]==']'){at++;return a;}
        while(true){
            a.add(value(depth));
            space();
            int separator=source[at++];
            if(separator==']')return a;
            if(separator!=',')throw new IllegalStateException();
        }
    }
    private String text() {
        if(source[at++]!='"')throw new IllegalStateException();
        int from=at, p=at, hash=0, c;
        while((c=source[p++])!='"'){
            if(c=='\\'||c<32)throw new IllegalStateException();
            hash=hash*31+c;
        }
        at=p;
        int n=p-1-from, bucket=(hash^(hash>>>16))&(labels.length-1);
        String old=labels[bucket];
        if(old!=null && old.length()==n){
            int i=0;
            while(i<n && old.charAt(i)==source[from+i])i++;
            if(i==n)return old;
        }
        return labels[bucket]=new String(source,from,n,StandardCharsets.US_ASCII);
    }
    private JsonElement number(){
        int start=at, p=at, digitStart, dot=-1, c;
        boolean negative=source[p]=='-';
        if(negative)p++;
        digitStart=p;
        long v=0;
        while((c=source[p])>='0'&&c<='9' || c=='.'){
            if(c=='.')dot=p;
            else v=v*10+c-'0';
            p++;
        }
        if(p==digitStart)throw new IllegalStateException();
        int digits=p-digitStart-(dot>=0?1:0), scale=p-dot-1;
        if(c=='e'||c=='E'||digits>14 || (dot>=0 && (scale<1||scale>12)) || (dot<0 && negative && v==0)){
            while(p<source.length && (c=source[p])>32 && c!=',' && c!=']' && c!='}')p++;
            at=p;
            return JsonParser.parseString(new String(source,start,p-start,StandardCharsets.US_ASCII));
        }
        at=p;
        if(dot<0)return new JsonPrimitive(negative?-v:v);
        return new JsonPrimitive(new Opt6Geometry.Decimal(v,negative?-scale:scale));
    }
}
