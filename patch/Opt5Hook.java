package com.htl.taczaddon.mixin;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.*;

/** Only the opt5$, opt6$ and opt9$ methods are copied into the existing configuration plugin. */
public final class Opt5Hook implements Opcodes {
    private static final String OWNER="com/example/taczmeshloader/core/PolyMesh";
    private static final String HELPER="com/htl/taczaddon/lib/client/Opt5Bake";
    private static final String CTOR="(Lcom/google/gson/JsonObject;FF[F)V";
    public static void opt9$assets(ClassNode type,String mixin) {
        if (!"com.htl.taczaddon.mixin.Opt9AssetsMixin".equals(mixin)
            || Boolean.getBoolean("htltacz.disableOpt9") || Boolean.getBoolean("htltacz.disableOpt8")
            || Boolean.getBoolean("htltacz.disableOpt7") || Boolean.getBoolean("htltacz.disableOpt6")
            || Boolean.getBoolean("htltacz.disableOpt5") || Boolean.getBoolean("htltacz.disableOpt4")
            || Boolean.getBoolean("htltacz.stockModelJson") || Boolean.getBoolean("htltacz.wideModelText"))
            return;
        String id="Lnet/minecraft/resources/ResourceLocation;";
        String desc="(Lcom/google/gson/Gson;Ljava/io/Reader;Ljava/lang/Class;Z)Ljava/lang/Object;";
        if ("com/tacz/guns/resource/manager/LazyJsonDataManager".equals(type.name)
            && !Boolean.getBoolean("htltacz.stockLazyJson")) {
            boolean model=false;
            for(FieldNode f:type.fields){
                if("dataClass".equals(f.name) && "Ljava/lang/Class;".equals(f.desc)
                        && (f.access&(ACC_STATIC|ACC_FINAL))==ACC_FINAL)model=true;
            }
            for (MethodNode m:type.methods) {
                if (!"readResourceElement".equals(m.name) || (m.access&ACC_STATIC)!=0 ||
                    !("(Lnet/minecraft/server/packs/resources/ResourceManager;"+id+")Lcom/google/gson/JsonElement;").equals(m.desc) ||
                    opt5$layout(m)!=-4669316945702877426L)continue;
                for (AbstractInsnNode op:m.instructions) {
                    if(op instanceof MethodInsnNode call && op.getOpcode()==INVOKESTATIC &&
                        "net/minecraft/util/GsonHelper".equals(call.owner) &&
                        "fromJson".equals(call.name) && desc.equals(call.desc)){
                        m.instructions.insertBefore(op,new VarInsnNode(ALOAD,2));
                        call.owner="com/htl/taczaddon/lib/client/Opt6Geometry";
                        call.name="lazy";
                        call.desc="(Lcom/google/gson/Gson;Ljava/io/Reader;Ljava/lang/Class;Z"+id+")Ljava/lang/Object;";
                        m.maxStack=Math.max(m.maxStack,5);
                        // Pass the real manager and declared target only on a known layout.
                        // Subclasses and other data types keep the complete reader.
                        if(model && !Boolean.getBoolean("htltacz.disableOpt13")){
                            var extra=new InsnList();
                            extra.add(new VarInsnNode(ALOAD,0));
                            extra.add(new VarInsnNode(ALOAD,0));
                            extra.add(new FieldInsnNode(GETFIELD,type.name,"dataClass","Ljava/lang/Class;"));
                            m.instructions.insertBefore(op,extra);
                            call.desc="(Lcom/google/gson/Gson;Ljava/io/Reader;Ljava/lang/Class;Z"+id+
                                "Ljava/lang/Object;Ljava/lang/Class;)Ljava/lang/Object;";
                            m.maxStack=Math.max(m.maxStack,7);
                        }
                        return;
                    }
                }
            }
        }
    }

    public static void opt6$model(ClassNode type,String mixin) {
        if (!"com.htl.taczaddon.mixin.Opt6ReaderMixin".equals(mixin)
            || !"com/example/taczmeshloader/tacz/TaczPolyMeshGunModel".equals(type.name)
            || Boolean.getBoolean("htltacz.disableOpt6") || Boolean.getBoolean("htltacz.disableOpt5")
            || Boolean.getBoolean("htltacz.disableOpt4") || Boolean.getBoolean("htltacz.stockModelJson"))
            return;
        String id="Lnet/minecraft/resources/ResourceLocation;";
        for (MethodNode m:type.methods) {
            if (!"loadPolyMesh".equals(m.name) || !("("+id+")V").equals(m.desc)
                    || (m.access&ACC_STATIC)!=0 || opt5$layout(m)!=1332808982743355816L) continue;
            for (AbstractInsnNode op:m.instructions) {
                if (op instanceof MethodInsnNode call && call.getOpcode()==INVOKESTATIC &&
                    "com/google/gson/JsonParser".equals(call.owner) && "parseReader".equals(call.name)
                    && "(Ljava/io/Reader;)Lcom/google/gson/JsonElement;".equals(call.desc)) {
                    m.instructions.insertBefore(op,new VarInsnNode(ALOAD,1));
                    call.owner="com/htl/taczaddon/lib/client/Opt6Geometry";
                    call.name="parse";call.desc="(Ljava/io/Reader;"+id+")Lcom/google/gson/JsonElement;";
                    m.maxStack=Math.max(m.maxStack,2);
                    opt5$batch(m,call);
                    return;
                }
            }
        }
    }

    // Retain the original order of parsing, adapter creation and construction.
    // Only replace a paired parse / single-use model constructor in loader 0.3.0.
    private static void opt5$batch(MethodNode m,MethodInsnNode reader) {
        for(int ver=4;ver<=13;ver++)if(Boolean.getBoolean("htltacz.disableOpt"+ver))return;
        if(Boolean.getBoolean("htltacz.stockMesh") || Boolean.getBoolean("htltacz.wideModelText") ||
                Boolean.getBoolean("htltacz.fullMeshJson"))return;
        String model="com/example/taczmeshloader/core/PolyMeshModel";
        String bone="Lcom/example/taczmeshloader/api/IPolyMeshBone;";
        String batch="com/htl/taczaddon/lib/client/Opt13Mesh";
        if(!(opt5$next(reader) instanceof MethodInsnNode cast) || cast.getOpcode()!=INVOKEVIRTUAL ||
            !"com/google/gson/JsonElement".equals(cast.owner) || !"getAsJsonObject".equals(cast.name) ||
            !"()Lcom/google/gson/JsonObject;".equals(cast.desc))return;
        if(!(opt5$next(cast) instanceof VarInsnNode store) || store.getOpcode()!=ASTORE || store.var!=4)return;
        AbstractInsnNode node=opt5$next(store);
        for(int i=0;i<6 && node!=null;i++)node=opt5$next(node);
        if(!(node instanceof TypeInsnNode create) || create.getOpcode()!=NEW || !model.equals(create.desc))return;
        var dup=opt5$next(create);
        if(dup==null || dup.getOpcode()!=DUP)return;
        if(!(opt5$next(dup) instanceof VarInsnNode arg) || arg.getOpcode()!=ALOAD || arg.var!=5)return;
        if(!(opt5$next(arg) instanceof VarInsnNode value) || value.getOpcode()!=ALOAD || value.var!=4)return;
        if(!(opt5$next(value) instanceof MethodInsnNode ctor) || ctor.getOpcode()!=INVOKESPECIAL ||
            !"<init>".equals(ctor.name) || !model.equals(ctor.owner) ||
            !("("+bone+"Lcom/google/gson/JsonObject;)V").equals(ctor.desc))return;
        m.instructions.insertBefore(reader,new LdcInsnNode(org.objectweb.asm.Type.getObjectType(OWNER)));
        reader.desc="(Ljava/io/Reader;Lnet/minecraft/resources/ResourceLocation;Ljava/lang/Class;)L"+batch+";";
        m.instructions.remove(cast);
        m.instructions.remove(create);
        m.instructions.remove(dup);
        m.instructions.set(ctor,new MethodInsnNode(INVOKESTATIC,batch,"construct",
            "("+bone+"L"+batch+";)L"+model+";",false));
        if(m.localVariables!=null)for(var v:m.localVariables){
            if(v.index==4 && "Lcom/google/gson/JsonObject;".equals(v.desc))v.desc="L"+batch+";";
        }
        m.maxStack=Math.max(m.maxStack,3);
    }

    // Check the executable layout of the known 0.3.0 reader. Ignore debug metadata,
    // labels, and stack-map compression. No class loading during mixin preparation.
    public static long opt5$layout(MethodNode m) {
        long h=1;
        for (AbstractInsnNode i=m.instructions.getFirst();i!=null;i=i.getNext()) {
            if (i.getOpcode()<0) continue;
            h=h*1000003L+i.getOpcode();
            if (i instanceof VarInsnNode x) h=h*31+x.var;
            if (i instanceof FieldInsnNode x) h=((h*31+x.owner.hashCode())*31+x.name.hashCode())*31+x.desc.hashCode();
            if (i instanceof MethodInsnNode x) h=((h*31+x.owner.hashCode())*31+x.name.hashCode())*31+x.desc.hashCode();
            if (i instanceof LdcInsnNode x) h=h*31+x.cst.hashCode();
            if (i instanceof IntInsnNode x) h=h*31+x.operand;
            if (i instanceof IincInsnNode x) h=(h*31+x.var)*31+x.incr;
            if (i instanceof TypeInsnNode x) h=h*31+x.desc.hashCode();
            if (i instanceof MultiANewArrayInsnNode x) h=(h*31+x.desc.hashCode())*31+x.dims;
        }
        return h;
    }
    private static AbstractInsnNode opt5$next(AbstractInsnNode n) {
        do { n=n.getNext(); } while (n!=null && n.getOpcode()<0);
        return n;
    }
    // 0.3.0 carries a source-line label between ISTORE 10 and ICONST_0.
    // Never walk past a stack-map frame or a real bytecode instruction.
    public static AbstractInsnNode opt5$previous(AbstractInsnNode node) {
        AbstractInsnNode prev=node.getPrevious();
        if (!Boolean.getBoolean("htltacz.disableOpt5")) {
            while (prev instanceof LabelNode || prev instanceof LineNumberNode) prev=prev.getPrevious();
        }
        return prev;
    }

    public static void opt5$wire(ClassNode type) {
        if (Boolean.getBoolean("htltacz.disableOpt5") || !OWNER.equals(type.name)) return;
        MethodNode ctor=null;
        boolean a=false,b=false;
        for (MethodNode m:type.methods) {
            if ("<init>".equals(m.name) && CTOR.equals(m.desc)) ctor=m;
            if ("parse2DArray".equals(m.name) && "(Lcom/google/gson/JsonArray;I)[[F".equals(m.desc))
                a=opt5$layout(m)==-1501631772379834806L;
            if ("parse3DArray".equals(m.name) && "(Lcom/google/gson/JsonArray;)[[[I".equals(m.desc))
                b=opt5$layout(m)==5442729848165283223L;
        }
        if (ctor==null || !a || !b || !ctor.tryCatchBlocks.isEmpty() || opt5$layout(ctor)!=-7268825301949766034L) return;

        AbstractInsnNode split=null;
        LabelNode finish=null;
        boolean expanded=false;
        int returns=0;
        for (AbstractInsnNode i:ctor.instructions) {
            if (i instanceof FrameNode f && f.type==F_NEW) expanded=true;
            if (i.getOpcode()==RETURN) returns++;
            if (i instanceof VarInsnNode x && x.getOpcode()==ISTORE && x.var==8) split=i;
            if (i instanceof JumpInsnNode j && j.getOpcode()==IF_ICMPGE) {
                AbstractInsnNode r=opt5$next(j.label);
                if (r!=null && r.getOpcode()==RETURN) finish=j.label;
            }
        }
        if (split==null || finish==null || returns!=1) return;
        String[] keys={"bakedX","bakedY","bakedZ","bakedNX","bakedNY","bakedNZ","bakedU","bakedV"};
        for(String key:keys) {
            boolean valid=false;
            for(FieldNode f:type.fields)
                if (key.equals(f.name) && "[F".equals(f.desc) && (f.access&ACC_STATIC)==0) valid=true;
            if (!valid) return;
        }

        InsnList w=new InsnList();
        LabelNode original=new LabelNode();
        w.add(new VarInsnNode(ALOAD,1));
        w.add(new VarInsnNode(FLOAD,2));
        w.add(new VarInsnNode(FLOAD,3));
        w.add(new VarInsnNode(ALOAD,4));
        w.add(new MethodInsnNode(INVOKESTATIC,HELPER,"bake","(Lcom/google/gson/JsonObject;FF[F)[[F",false));
        w.add(new VarInsnNode(ASTORE,9));
        w.add(new VarInsnNode(ALOAD,9));
        w.add(new JumpInsnNode(IFNULL,original));
        w.add(new VarInsnNode(ALOAD,9));
        w.add(new InsnNode(ICONST_0));
        w.add(new InsnNode(AALOAD));
        w.add(new InsnNode(ARRAYLENGTH));
        w.add(new VarInsnNode(ISTORE,13));
        w.add(new VarInsnNode(ALOAD,0));
        w.add(new VarInsnNode(ILOAD,13));
        w.add(new FieldInsnNode(PUTFIELD,OWNER,"vertexCount","I"));
        for(int i=0;i<keys.length;i++){
            w.add(new VarInsnNode(ALOAD,0));
            w.add(new VarInsnNode(ALOAD,9));
            w.add(new IntInsnNode(BIPUSH,i));
            w.add(new InsnNode(AALOAD));
            w.add(new FieldInsnNode(PUTFIELD,OWNER,keys[i],"[F"));
        }
        // Preserve the single TAIL, the original local types and the existing
        // MixinExtras @Local ordinals. No second exported-normal pass is needed.
        w.add(new InsnNode(ICONST_0));
        w.add(new TypeInsnNode(ANEWARRAY,"[F"));
        w.add(new InsnNode(DUP));
        w.add(new VarInsnNode(ASTORE,10));
        w.add(new VarInsnNode(ASTORE,11));
        w.add(new InsnNode(ICONST_0));
        w.add(new TypeInsnNode(ANEWARRAY,"[[I"));
        w.add(new VarInsnNode(ASTORE,12));
        w.add(new InsnNode(ICONST_0));
        w.add(new VarInsnNode(ISTORE,14));
        w.add(new VarInsnNode(ILOAD,13));
        w.add(new VarInsnNode(ISTORE,15));
        w.add(new JumpInsnNode(GOTO,finish));
        w.add(original);
        Object[] locals={OWNER,"com/google/gson/JsonObject",Opcodes.FLOAT,Opcodes.FLOAT,"[F",
                         Opcodes.FLOAT,Opcodes.FLOAT,Opcodes.FLOAT,Opcodes.INTEGER};
        w.add(new FrameNode(expanded?F_NEW:F_FULL,locals.length,locals,0,null));
        ctor.instructions.insert(split,w);
        ctor.maxStack=Math.max(ctor.maxStack,4);
        if(!Boolean.getBoolean("htltacz.disableOpt13") && !Boolean.getBoolean("htltacz.fullMeshJson")){
            type.fields.add(new FieldNode(ACC_PRIVATE|ACC_STATIC|ACC_FINAL|ACC_SYNTHETIC,
                "htl$opt13Direct","Z",null,1));
        }
    }
}
