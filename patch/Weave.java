import java.nio.file.*;
import java.io.*;
import java.util.*;
import java.util.zip.*;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;
import org.objectweb.asm.tree.analysis.*;
import org.objectweb.asm.commons.*;

public class Weave implements Opcodes {
    static final String PKG="com/htl/taczaddon/";
    static final String PLUGIN=PKG+"mixin/HtlMixinPlugin", HOOK=PKG+"mixin/Opt5Hook";
    static final String LIB=PKG+"lib/client/", INDEX=LIB+"IndexedMesh", BAKE=LIB+"Opt5Bake";
    static final String PLAN=INDEX+"$Plan", CACHE=INDEX+"$Cache", SMALL=LIB+"Opt5Plan";
    static final String FX=LIB+"GunFx", DISPLAY=LIB+"Opt6Display";
    static final String HELD=PKG+"mixin/BedrockGunModelMixin";
    static final String ITEM="Lnet/minecraft/world/item/ItemStack;";
    static final Path BIN=Path.of("build/classes"), OUT=Path.of("build/overlay");
    public static void check(boolean ok,String msg) { if(!ok)throw new IllegalStateException(msg); }
    static ClassNode read(byte[] b) {
        ClassNode c=new ClassNode(); new ClassReader(b).accept(c,0); return c;
    }
    static byte[] entry(ZipFile z,String name)throws Exception{
        try(var in=z.getInputStream(z.getEntry(name+".class"))){return in.readAllBytes();}
    }
    static void emit(String name,byte[] data)throws Exception{
        ClassNode c=read(data);
        check(c.version==V21&&c.name.equals(name),"type "+name);
        for(MethodNode m:c.methods){
            for(var i:m.instructions){
                if(i instanceof MethodInsnNode mi)check(!mi.owner.equals(HOOK),"hook leaked");
                if(i instanceof FieldInsnNode f){
                    check(!f.owner.equals(HOOK),"hook leaked");
                    if(name.equals(PLUGIN)&&f.owner.equals(PLUGIN))
                        check(c.fields.stream().anyMatch(v->v.name.equals(f.name)&&v.desc.equals(f.desc)),"field "+f.name);
                }
            }
            new Analyzer<BasicValue>(new BasicVerifier()).analyze(c.name,m);
        }
        Path path=OUT.resolve(name+".class"); Files.createDirectories(path.getParent());
        Files.write(path,data);
        System.out.println("verified "+name+" "+data.length);
    }
    static void output(ClassNode c)throws Exception{
        ClassWriter w=new ClassWriter(ClassWriter.COMPUTE_MAXS);
        c.accept(w);emit(c.name,w.toByteArray());
    }
    static MethodNode one(ClassNode c,String name) {
        var ms=c.methods.stream().filter(m->m.name.equals(name)).toList();
        check(ms.size()==1,"expected one "+name); return ms.get(0);
    }
    static void patchPlugin(ZipFile z)throws Exception {
        ClassNode original=read(entry(z,PLUGIN)), code=new ClassNode();
        new ClassReader(Files.readAllBytes(BIN.resolve(HOOK+".class"))).accept(
            new ClassRemapper(code,new SimpleRemapper(ASM9,HOOK,PLUGIN)),0);
        check(original.methods.stream().noneMatch(m->m.name.startsWith("opt5$")),"already patched");
        int copied=0;
        for(MethodNode m:code.methods) if(m.name.startsWith("opt5$")||m.name.startsWith("opt6$")||m.name.startsWith("opt9$")){
            m.access=ACC_PRIVATE|ACC_STATIC;
            original.methods.add(m);copied++;
        }
        check(copied==7,"expected hook methods");
        var layout=one(original,"opt$layout");
        int prev=0;
        for (var op:layout.instructions.toArray()) if (op instanceof MethodInsnNode mi &&
                mi.name.equals("getPrevious") && mi.desc.equals("()Lorg/objectweb/asm/tree/AbstractInsnNode;")) {
            layout.instructions.set(mi,new MethodInsnNode(INVOKESTATIC,PLUGIN,"opt5$previous",
                "(Lorg/objectweb/asm/tree/AbstractInsnNode;)Lorg/objectweb/asm/tree/AbstractInsnNode;",false));
            prev++;
        }
        check(prev==2,"layout references");
        var m=one(original,"preApply");
        var extra=new InsnList();
        extra.add(new VarInsnNode(ALOAD,2));
        extra.add(new VarInsnNode(ALOAD,3));
        extra.add(new MethodInsnNode(INVOKESTATIC,PLUGIN,"opt6$model","(Lorg/objectweb/asm/tree/ClassNode;Ljava/lang/String;)V",false));
        extra.add(new VarInsnNode(ALOAD,2));
        extra.add(new VarInsnNode(ALOAD,3));
        extra.add(new MethodInsnNode(INVOKESTATIC,PLUGIN,"opt9$assets","(Lorg/objectweb/asm/tree/ClassNode;Ljava/lang/String;)V",false));
        m.instructions.insert(extra);
        int sites=0;
        for(AbstractInsnNode i:m.instructions.toArray()) if(i instanceof MethodInsnNode call &&
            call.owner.equals(PLUGIN)&&call.name.equals("opt$bind")) {
            var next=i.getNext();
            while(next!=null&&next.getOpcode()<0)next=next.getNext();
            check(next!=null&&next.getOpcode()==RETURN,"unexpected end of plugin");
            InsnList add=new InsnList();
            add.add(new VarInsnNode(ALOAD,2));
            add.add(new MethodInsnNode(INVOKESTATIC,PLUGIN,"opt5$wire","(Lorg/objectweb/asm/tree/ClassNode;)V",false));
            m.instructions.insert(i,add); sites++;
        }
        check(sites==1,"missing Opt4 path");
        output(original);
    }
    static void patchReset(ZipFile z)throws Exception {
        ClassNode c=read(entry(z,INDEX));
        var m=one(c,"invalidate"); int count=0;
        for(var i:m.instructions.toArray()) if(i instanceof FieldInsnNode f && f.getOpcode()==PUTSTATIC &&
                f.owner.equals(INDEX)&&f.name.equals("current")){
            m.instructions.insert(i,new MethodInsnNode(INVOKESTATIC,BAKE,"invalidate","()V",false));count++;
        }
        check(count==1,"missing resource reload");
        var submit=one(c,"submit");
        int draws=0;
        for (var op:submit.instructions.toArray()) if(op instanceof MethodInsnNode call &&
                call.owner.equals(INDEX)&&call.name.equals("transform")) {
            InsnList compact=new InsnList();
            LabelNode full=new LabelNode();
            compact.add(new VarInsnNode(ALOAD,3));
            compact.add(new FieldInsnNode(GETFIELD,PLAN,"opt5Bits","I"));
            compact.add(new JumpInsnNode(IFLT,full));
            compact.add(new VarInsnNode(ALOAD,3));
            compact.add(new VarInsnNode(ALOAD,0));
            compact.add(new VarInsnNode(ALOAD,1));
            compact.add(new FieldInsnNode(GETSTATIC,INDEX,"xyz","[F"));
            compact.add(new FieldInsnNode(GETSTATIC,INDEX,"normals","[F"));
            for(int i=4;i<=6;i++)compact.add(new VarInsnNode(ILOAD,i));
            compact.add(new MethodInsnNode(INVOKEVIRTUAL,PLAN,"opt5$emit",
                "(Lcom/mojang/blaze3d/vertex/VertexConsumer;[F[F[FIII)V",false));
            compact.add(new InsnNode(RETURN));
            compact.add(full);
            compact.add(new FrameNode(F_SAME,0,null,0,null));
            submit.instructions.insert(op,compact);draws++;
        }
        check(draws==1,"drawing path");
        output(c);
    }
    static void compactPlans(ZipFile z)throws Exception{
        ClassNode plan=read(entry(z,PLAN)), code=new ClassNode();
        new ClassReader(Files.readAllBytes(BIN.resolve(SMALL+".class"))).accept(
            new ClassRemapper(code,new SimpleRemapper(ASM9,SMALL,PLAN)),0);
        check(plan.fields.size()==3 && plan.methods.size()==2,"unexpected plan");
        plan.fields.add(new FieldNode(ACC_FINAL,"opt5Bits","I",null,null));
        plan.methods.remove(one(plan,"<init>"));
        plan.methods.addAll(code.methods);
        var matches=one(plan,"matches");
        int size=0,tag=0;
        for(var op:matches.instructions.toArray())if(op instanceof FieldInsnNode f &&
                f.owner.equals(PLAN)&&f.name.equals("corners")&&op.getOpcode()==GETFIELD){
            var after=op.getNext();
            if(after.getOpcode()==ARRAYLENGTH){
                matches.instructions.set(op,new MethodInsnNode(INVOKEVIRTUAL,PLAN,"opt5$count","()I",false));
                matches.instructions.remove(after);size++;
            }else{
                check(after.getOpcode()==ILOAD && after.getNext().getOpcode()==IALOAD,"unexpected route access");
                matches.instructions.remove(op);
                matches.instructions.set(after.getNext(),new MethodInsnNode(INVOKEVIRTUAL,PLAN,"opt5$tag","(I)I",false));
                tag++;
            }
        }
        check(size==2&&tag==1,"layout check must read full index");
        output(plan);
        ClassNode cache=read(entry(z,CACHE));
        var index=one(cache,"index");
        int sites=0;
        for(var op:index.instructions.toArray()) if(op instanceof VarInsnNode v && v.getOpcode()==ILOAD &&
            v.var==2 && op.getPrevious().getOpcode()==ICONST_4 && op.getNext().getOpcode()==IMUL) {
            InsnList words=new InsnList();
            words.add(new VarInsnNode(ALOAD,4));
            words.add(new FieldInsnNode(GETFIELD,PLAN,"corners","[I"));
            words.add(new InsnNode(ARRAYLENGTH));
            index.instructions.insertBefore(op,words);index.instructions.remove(op);sites++;
        }
        check(sites==1,"charge actual size");output(cache);
    }
    static void fullVertices(ClassNode fx) {
        MethodNode m=one(fx,"opt$emit");
        String consumer="Lcom/mojang/blaze3d/vertex/VertexConsumer;";
        check((m.access&ACC_STATIC)!=0 && m.desc.equals("("+consumer+
            "Lcom/mojang/blaze3d/vertex/PoseStack;[I[F[I[FIZZ[F)V"),"FX emission descriptor");
        // A declined fast path falls directly through to the original code.
        InsnList entry=new InsnList();
        for (int i:new int[]{0,2,4,5}) entry.add(new VarInsnNode(ALOAD,i));
        for (int i=6;i<=8;i++) entry.add(new VarInsnNode(ILOAD,i));
        entry.add(new VarInsnNode(ALOAD,9));
        entry.add(new MethodInsnNode(INVOKESTATIC,LIB+"Opt7Effects","submit",
            "("+consumer+"[I[I[FIZZ[F)Z",false));
        LabelNode original=new LabelNode();
        entry.add(new JumpInsnNode(IFEQ,original));
        entry.add(new InsnNode(RETURN));
        entry.add(original);
        entry.add(new FrameNode(F_SAME,0,null,0,null));
        m.instructions.insert(entry);
    }
    static void patchEffects(ZipFile z)throws Exception{
        ClassNode held=read(entry(z,HELD)), fx=read(entry(z,FX));
        MethodNode scope=one(held,"htl$clearSight");
        check(scope.desc.startsWith("(Lcom/tacz/guns/client/model/BedrockGunModel;"+
                "Lcom/mojang/blaze3d/vertex/PoseStack;"+ITEM),"held stack slot");
        int fields=0,clears=0;
        for(var i:scope.instructions.toArray()){
            if(i instanceof MethodInsnNode call && call.owner.equals(FX)&&call.name.equals("opt$dropClips")){
                scope.instructions.insertBefore(i,new MethodInsnNode(INVOKESTATIC,DISPLAY,"end","()V",false));
                clears++;
            }
            if(i instanceof FieldInsnNode f && f.getOpcode()==PUTSTATIC && f.owner.equals(LIB+"MeshPass")
                && f.name.equals("active") && fields++==0){
                InsnList add=new InsnList();
                add.add(new VarInsnNode(ALOAD,3));
                add.add(new MethodInsnNode(INVOKESTATIC,DISPLAY,"begin","("+ITEM+")V",false));
                scope.instructions.insert(i,add);
            }
        }
        check(fields==3 && clears==3 && scope.tryCatchBlocks.size()==2,"held entry/normal/exception");
        int queries=0,reads=0;
        for(MethodNode m:fx.methods){
            if(m.name.equals("render")){
                for(var op:m.instructions.toArray()) if(op instanceof MethodInsnNode mi &&
                    mi.getOpcode()==INVOKESTATIC && mi.owner.equals("com/tacz/guns/api/TimelessAPI") &&
                    mi.name.equals("getGunDisplay") && mi.desc.equals("("+ITEM+")Ljava/util/Optional;")){
                    mi.owner=DISPLAY;mi.name="resolve";queries++;
                }
            }else if(m.name.equals("lambda$mesh$0")){
                for(var op:m.instructions.toArray()) if(op instanceof MethodInsnNode mi &&
                    mi.getOpcode()==INVOKEVIRTUAL && mi.owner.equals("com/google/gson/JsonElement") &&
                    mi.name.equals("getAsFloat") && mi.desc.equals("()F")){
                    m.instructions.set(mi,new MethodInsnNode(INVOKESTATIC,BAKE,"fxNumber","(Lcom/google/gson/JsonElement;)F",false));
                    reads++;
                }
            }
        }
        check(queries==1 && reads==1,"unexpected FX sites");
        for(String name:List.of("reset","beginFrame"))
            one(fx,name).instructions.insert(new MethodInsnNode(INVOKESTATIC,DISPLAY,"end","()V",false));
        fullVertices(fx);
        output(held);output(fx);
    }
    // A client-only, optional target selects the existing plugin. No dependency
    // on shader mods and no injection into the game's global JSON reader.
    static void optionalReader(ZipFile z,String simple,String... types)throws Exception{
        String name=PKG+"mixin/"+simple;
        check(z.getEntry(name+".class")==null,"unexpected reader mixin");
        ClassWriter w=new ClassWriter(0);
        w.visit(V21,ACC_PUBLIC|ACC_SUPER|ACC_ABSTRACT,name,null,"java/lang/Object",null);
        w.visitAnnotation("Lorg/spongepowered/asm/mixin/Pseudo;",false).visitEnd();
        AnnotationVisitor mix=w.visitAnnotation("Lorg/spongepowered/asm/mixin/Mixin;",false);
        AnnotationVisitor targets=mix.visitArray("targets");
        for (String target:types)targets.visit(null,target);
        targets.visitEnd(); mix.visit("remap",false);mix.visitEnd();
        w.visitEnd();emit(name,w.toByteArray());
    }
    // Reuse the original action guard's running tracks and transition
    // targets. Only the Peacekeeper's bolt should count while aiming.
    static void patchSpin(ZipFile z)throws Exception {
        String name=PKG+"mixin/CarGunMotionMixin", spin=LIB+"Opt11Spin";
        ClassNode c=read(entry(z,name));
        MethodNode guard=one(c,"hasActionPose");
        check(guard.desc.equals("("+ITEM+"F)Z") && (guard.access & (ACC_PRIVATE|ACC_STATIC))==
              (ACC_PRIVATE|ACC_STATIC) && guard.maxLocals==9,"action guard signature");
        check(Arrays.stream(one(c,"htltacz$alignInView").instructions.toArray()).filter(op->
              op instanceof MethodInsnNode m && m.owner.equals(name) && m.name.equals(guard.name)
              && m.desc.equals(guard.desc) && m.getOpcode()==INVOKESTATIC).count()==1,
              "sight alignment guard");
        var ops=Arrays.stream(guard.instructions.toArray()).filter(x->x.getOpcode()>=0).toList();
        check(ops.get(0) instanceof VarInsnNode aim && aim.getOpcode()==FLOAD && aim.var==1 &&
              ops.get(1) instanceof LdcInsnNode ads && Float.valueOf(.78f).equals(ads.cst) &&
              ops.get(2).getOpcode()==FCMPL && ops.get(3).getOpcode()==IFLT &&
              ops.get(4).getOpcode()==ICONST_0 && ops.get(5).getOpcode()==IRETURN,
              "ADS threshold");
        LabelNode scan=((JumpInsnNode)ops.get(3)).label;
        LabelNode yes=null, again=null;
        AbstractInsnNode site=null;
        for(int i=2;i+3<ops.size();i++){
            if(ops.get(i) instanceof MethodInsnNode run && run.name.equals("isRunning") &&
               ops.get(i+1).getOpcode()==IFNE && ops.get(i+2).getOpcode()==GOTO){
                check(again==null,"running track"); again=((JumpInsnNode)ops.get(i+2)).label;
            }
            if(ops.get(i) instanceof LdcInsnNode test && "reload".equals(test.cst)){
                check(site==null && ops.get(i-2) instanceof VarInsnNode set && set.getOpcode()==ASTORE &&
                      set.var==8 && ops.get(i-1) instanceof VarInsnNode clip && clip.getOpcode()==ALOAD &&
                      clip.var==8 && ops.get(i+1) instanceof MethodInsnNode fn &&
                      fn.name.equals("startsWith") && ops.get(i+2).getOpcode()==IFNE,"clip check");
                site=ops.get(i-1);yes=((JumpInsnNode)ops.get(i+2)).label;
            }
        }
        check(site!=null && again!=null && yes!=null,"pose guard offsets");
        // Bypass the ADS early return only for this gun. Keep every original
        // action predicate disabled in ADS, including after a bolt ends.
        InsnList high=new InsnList();
        high.add(new VarInsnNode(ALOAD,0));
        high.add(new MethodInsnNode(INVOKESTATIC,spin,"target","("+ITEM+")Z",false));
        high.add(new JumpInsnNode(IFNE,scan));
        guard.instructions.insertBefore(ops.get(4),high);
        InsnList active=new InsnList();
        active.add(new VarInsnNode(ALOAD,8));
        active.add(new VarInsnNode(ALOAD,0));
        active.add(new MethodInsnNode(INVOKESTATIC,spin,"playing","(Ljava/lang/String;"+ITEM+")Z",false));
        active.add(new JumpInsnNode(IFNE,yes));
        active.add(new VarInsnNode(FLOAD,1));
        active.add(new LdcInsnNode(.78f));
        active.add(new InsnNode(FCMPL));
        active.add(new JumpInsnNode(IFGE,again));
        guard.instructions.insertBefore(site,active);
        output(c);
    }
    public static void main(String[] args)throws Exception{
        try(ZipFile z=new ZipFile(args[0])){
            patchPlugin(z);patchReset(z);compactPlans(z);patchEffects(z);patchSpin(z);
            optionalReader(z,"Opt6ReaderMixin","com.example.taczmeshloader.tacz.TaczPolyMeshGunModel");
            optionalReader(z,"Opt9AssetsMixin","com.tacz.guns.resource.manager.LazyJsonDataManager");
            for(String name:List.of(BAKE,BAKE+"$Pool",LIB+"Opt5Shapes",DISPLAY,
                    LIB+"Opt7Effects",LIB+"Opt9Animation",LIB+"Opt11Spin",LIB+"Opt13Mesh",LIB+"Opt6Files",LIB+"Opt6Geometry",LIB+"Opt6Geometry$Replay",LIB+"Opt6Geometry$Decimal",
                    LIB+"Opt6Geometry$Indices",LIB+"Opt6Geometry$Values",LIB+"Opt6Geometry$AsciiReplay")){
                check(z.getEntry(name+".class")==null,"already exists");
                emit(name,Files.readAllBytes(BIN.resolve(name+".class")));
            }
        }
    }
}
