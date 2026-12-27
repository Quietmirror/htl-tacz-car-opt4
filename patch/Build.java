import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;
import org.objectweb.asm.tree.analysis.*;

public final class Build implements Opcodes {
    static final String ROOT = "com/htl/taczaddon/", CLIENT = ROOT + "lib/client/";
    static final String LIGHT = CLIENT+"ArsenalLightPatch", HUD = ROOT+"client/ArsenalType";
    static final String HOT = CLIENT+"HotbarTextures", FX = CLIENT+"GunFx";
    static final String SCOPE = ROOT+"mixin/BedrockGunModelMixin", SKINS = ROOT+"skin/client/ClientSkins";
    static final String PLUGIN = ROOT+"mixin/HtlMixinPlugin", INDEX=CLIENT+"IndexedMesh";
    static final Path BIN = Path.of("work/classes"), OUT = Path.of("work/changed");
    static void require(boolean b,String message) { if(!b) throw new IllegalStateException(message); }
    static ClassNode read(byte[] bytes) {
        ClassNode n = new ClassNode();
        new ClassReader(bytes).accept(n,ClassReader.EXPAND_FRAMES);
        return n;
    }
    static MethodNode method(ClassNode n, String name) {
        List<MethodNode> m = n.methods.stream().filter(x->x.name.equals(name)).toList();
        require(m.size()==1,n.name+"/"+name); return m.getFirst();
    }
    static void write(ClassNode n,Path dir,int flags) throws Exception {
        ClassWriter cw = new ClassWriter(flags);
        n.accept(cw);
        byte[] bytes = cw.toByteArray();
        ClassNode built = read(bytes);
        for(MethodNode m:built.methods) {
            require((m.access & (ACC_NATIVE|ACC_ABSTRACT)) == 0,"stub in "+n.name+"."+m.name);
            new Analyzer<BasicValue>(new BasicVerifier()).analyze(n.name,m);
        }
        Path file=dir.resolve(n.name+".class");
        Files.createDirectories(file.getParent());
        Files.write(file,bytes);
    }
    static void graft(ClassNode n,String replace) throws Exception {
        graft(n,replace,BIN);
    }
    static void graft(ClassNode n,String replace,Path overlay) throws Exception {
        ClassNode extra = read(Files.readAllBytes(overlay.resolve(n.name+".class")));
        require(extra.name.equals(n.name) && n.version==V21 && extra.version==V21,"class target");
        if(replace!=null) {
            MethodNode orig=method(n,replace), opt=method(extra,replace);
            require(orig.desc.equals(opt.desc) && orig.access==opt.access,"descriptor "+replace);
            n.methods.set(n.methods.indexOf(orig),opt);
        }
        for(FieldNode f:extra.fields) if(f.name.startsWith("opt$")) n.fields.add(f);
        for(MethodNode m:extra.methods) if(m.name.startsWith("opt$")) n.methods.add(m);
    }
    static void hotbar(ClassNode n) throws Exception {
        graft(n,null);
        InsnList list=method(n,"tick").instructions;
        // Replace only the literal array in the speculative gun body path.
        List<AbstractInsnNode> keys=new ArrayList<>();
        for(AbstractInsnNode i:list) if(i instanceof LdcInsnNode c && "_s.png".equals(c.cst)) keys.add(i);
        require(keys.size()==1,"specular key");
        AbstractInsnNode first=keys.getFirst();
        for(int i=0;i<8;i++) first=first.getPrevious();
        int[] pattern={ICONST_3,ANEWARRAY,DUP,ICONST_0,LDC,AASTORE,DUP,ICONST_1,LDC,AASTORE,DUP,ICONST_2,LDC,AASTORE};
        AbstractInsnNode end=first;
        for(int j=0;j<pattern.length;j++,end=end.getNext()) {
            require(end.getOpcode()==pattern[j],"PBR array at "+j);
            if(j==4 || j==12) require(((LdcInsnNode)end).cst.equals(j==4?".png":"_n.png"),"suffix");
        }
        require(end instanceof VarInsnNode var && var.var==10 && var.getOpcode()==ASTORE,"suffix store");
        list.insertBefore(first,new MethodInsnNode(INVOKESTATIC,HOT,"opt$bodyTextures","()[Ljava/lang/String;",false));
        while(first!=end){AbstractInsnNode next=first.getNext(); list.remove(first); first=next;}
        int meta=0,dedup=0;
        for(String name:List.of("tick","lambda$tick$0")) {
            InsnList calls=method(n,name).instructions;
            for(AbstractInsnNode op:calls.toArray()) if(op instanceof MethodInsnNode c){
                if(c.name.equals("getModelTexture") && c.owner.startsWith("com/tacz/guns/client/resource/")) {
                    MethodNode get=method(n,name.equals("tick")?"opt$gunTexture":"opt$partTexture");
                    require(get.desc.equals("(L"+c.owner+";)"+c.desc.substring(2)),"metadata signature");
                    calls.set(c,new MethodInsnNode(INVOKESTATIC,HOT,get.name,get.desc,false));meta++;
                } else if(c.owner.equals(HOT) && c.name.equals("offer") &&
                          c.getPrevious() instanceof MethodInsnNode source && source.name.equals("texture")) {
                    c.name="opt$offerOnce";dedup++;
                }
            }
        }
        for(String name:List.of("reset","tick")){
            InsnList init=method(n,name).instructions;
            init.insert(new MethodInsnNode(INVOKESTATIC,HOT,"opt$startOffers","()V",false));
            if(name.equals("reset"))init.insert(new MethodInsnNode(INVOKESTATIC,INDEX,"invalidate","()V",false));
        }
        require(meta==2 && dedup==1,"preload calls");
    }
    static MethodNode drawMesh(ClassNode n) {
        return n.methods.stream().filter(m->m.name.equals("drawMesh")&&m.desc.endsWith("FFFI)V")).findFirst().orElseThrow();
    }
    record Segment(AbstractInsnNode start,LabelNode end) {}
    static Segment findLoop(MethodNode m) {
        // The panel branch ends with a jump past the non-panel emission loop.
        for(AbstractInsnNode i:m.instructions) {
            if(!(i instanceof VarInsnNode v) || v.var!=11 || v.getOpcode()!=ILOAD ||
                    !(v.getNext() instanceof JumpInsnNode cond) || cond.getOpcode()!=IFEQ) continue;
            if(!(cond.label.getPrevious() instanceof JumpInsnNode exit) || exit.getOpcode()!=GOTO) continue;
            AbstractInsnNode first=cond.label;
            while(first.getOpcode()<0) first=first.getNext();
            if(!(first instanceof VarInsnNode a && a.getOpcode()==ALOAD && a.var==20)) continue;
            int trig=0, normals=0, coverage=0;
            for(AbstractInsnNode k=first;k!=exit.label;k=k.getNext()) {
                if(k instanceof FieldInsnNode f && f.name.equals("coverage")) coverage++;
                if(k instanceof MethodInsnNode call) {
                    if(call.owner.equals("net/minecraft/util/Mth") && Set.of("sin","cos").contains(call.name)) trig++;
                    if(call.name.equals("setNormal")) normals++;
                }
            }
            require(trig==2 && normals==2 && coverage==2,"FX loop shape");
            return new Segment(first,exit.label);
        }
        throw new IllegalStateException("panel exit not found");
    }
    static void effects(ClassNode n) throws Exception {
        graft(n,"lasts");
        int clips=0;
        for(MethodNode render:n.methods) if(render.name.equals("render"))
            for(AbstractInsnNode i:render.instructions) if(i instanceof MethodInsnNode c &&
                    c.owner.equals(FX) && c.name.equals("clipTime")){
                c.name="opt$clip"; clips++;
            }
        require(clips==2,"render clip lookups");
        MethodNode m=drawMesh(n);
        Segment seg=findLoop(m);
        InsnList list=m.instructions, patch=new InsnList();
        for(int i:new int[]{12,1,16,19,20,28}) patch.add(new VarInsnNode(ALOAD,i));
        for(int i:new int[]{26,9,27}) patch.add(new VarInsnNode(ILOAD,i));
        patch.add(new VarInsnNode(ALOAD,7));
        patch.add(new FieldInsnNode(GETFIELD,FX+"$Mesh","coverage","[F"));
        MethodNode emit=method(n,"opt$emit");
        patch.add(new MethodInsnNode(INVOKESTATIC,FX,emit.name,emit.desc,false));
        list.insertBefore(seg.start,patch);
        Set<AbstractInsnNode> removed=new HashSet<>();
        for(AbstractInsnNode p=seg.start;p!=seg.end;) {
            removed.add(p); AbstractInsnNode next=p.getNext(); list.remove(p); p=next;
        }
        m.localVariables.removeIf(v->removed.contains(v.start)||removed.contains(v.end));
    }
    static void scope(ClassNode n) {
        MethodNode m=method(n,"htl$clearSight"); int fences=0;
        for(AbstractInsnNode i:m.instructions.toArray()) if(i instanceof FieldInsnNode f &&
                f.owner.equals(CLIENT+"MeshPass")&&f.getOpcode()==PUTSTATIC&&f.name.equals("active")) {
            m.instructions.insert(i,new MethodInsnNode(INVOKESTATIC,FX,"opt$dropClips","()V",false));
            fences++;
        }
        require(fences==3 && m.tryCatchBlocks.size()==2,"draw scope cleanup");
    }
    static void skinMerge(ClassNode n) {
        MethodNode m=method(n,"merge"); int copies=0,guard=0;
        for(AbstractInsnNode i:method(n,"present").instructions) if(i instanceof MethodInsnNode c &&
            c.owner.equals("com/google/gson/JsonObject") && c.name.equals("deepCopy"))guard++;
        for(AbstractInsnNode i:m.instructions.toArray()) if(i instanceof MethodInsnNode c &&
            c.owner.equals("com/google/gson/JsonElement") && c.name.equals("deepCopy") &&
            i.getNext() instanceof MethodInsnNode add && add.name.equals("add")){
            m.instructions.remove(i); copies++;
        }
        require(guard==1 && copies==1,"skin override isolation");
    }
    static byte[] readEntry(ZipFile z,String n) throws IOException {
        try(InputStream s=z.getInputStream(z.getEntry(n+".class"))){return s.readAllBytes();}
    }
    public static void main(String[] args) throws Exception {
        try(ZipFile z=new ZipFile(args[0])){
            for(String suffix:List.of("","$Plan","$Ticket","$Cache")){
                String key=INDEX+suffix;
                require(z.getEntry(key+".class")==null,"new class collision");
                ClassNode impl=read(Files.readAllBytes(BIN.resolve(key+".class")));
                require(impl.name.equals(key)&&impl.version==V21,"indexed module");
                write(impl,OUT,ClassWriter.COMPUTE_MAXS);
            }
            for(String name:List.of(HUD,HOT,LIGHT,FX,SCOPE,SKINS,PLUGIN)){
                ClassNode n=read(readEntry(z,name));
                if(name.equals(SKINS)) skinMerge(n);
                if(name.equals(SCOPE)) scope(n);
                if(name.equals(PLUGIN)) graft(n,"preApply");
                if(name.equals(LIGHT)) graft(n,"render");
                if(name.equals(HUD)) graft(n,"draw");
                if(name.equals(HOT)) hotbar(n);
                if(name.equals(FX)) effects(n);
                write(n,OUT,ClassWriter.COMPUTE_MAXS);
                System.out.println("ASM OK "+name);
            }
        }
    }
}
