package com.htl.taczaddon.mixin;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.*;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

// This overlay only supplies preApply and opt$ helpers to the shipped plugin.
// No new mixin registration, external class loading or additional dependency.
public final class HtlMixinPlugin {
    private static final String OWNER="com/example/taczmeshloader/core/PolyMesh";
    private static final String DRAW="(Lcom/mojang/blaze3d/vertex/PoseStack$Pose;Lcom/mojang/blaze3d/vertex/VertexConsumer;IIFFFF)V";
    private static final String START="(Lcom/mojang/blaze3d/vertex/VertexConsumer;[F[F[FIIII)I";
    private static final String PATH="com/htl/taczaddon/lib/client/IndexedMesh";

    private static boolean opt$field(ClassNode type, String name, String desc) {
        for (FieldNode f:type.fields)
            if(name.equals(f.name)&&desc.equals(f.desc)&&(f.access&Opcodes.ACC_STATIC)==0)return true;
        return false;
    }
    private static MethodNode opt$method(ClassNode type, String name, String desc, int expected) {
        for(MethodNode m:type.methods){
            if (!name.equals(m.name)||!desc.equals(m.desc)||(m.access&Opcodes.ACC_STATIC)!=0)continue;
            int size=0;
            for(AbstractInsnNode i=m.instructions.getFirst();i!=null;i=i.getNext())
                if(i.getOpcode()>=0) size++;
            if(size==expected)return m;
        }
        return null;
    }
    private static AbstractInsnNode opt$start(MethodNode method,int calls) {
        if(method==null)return null;
        AbstractInsnNode init=null;
        boolean input=false,color=false;
        for(AbstractInsnNode i=method.instructions.getFirst();i!=null;i=i.getNext()) {
            if(i instanceof MethodInsnNode call && OWNER.equals(call.owner)){
                if("emitFast".equals(call.name)&&init!=null)calls--;
                if("packed".equals(call.name)&&"()[F".equals(call.desc))input=true;
            }
            if(i instanceof VarInsnNode var && var.getOpcode()==Opcodes.ISTORE && var.var==10)color=true;
            if(i.getOpcode()==Opcodes.ICONST_0 && input && color && i.getNext() instanceof VarInsnNode put
               && put.getOpcode()==Opcodes.ISTORE && put.var==11) init=i;
        }
        return calls==0?init:null;
    }
    private static void opt$bind(MethodNode m,AbstractInsnNode index) {
        InsnList pre=new InsnList();
        pre.add(new VarInsnNode(Opcodes.ALOAD,2)); // the effective sink, including Sodium/Iris wrappers
        pre.add(new VarInsnNode(Opcodes.ALOAD,9)); // result of packed() after wing deformation
        pre.add(new VarInsnNode(Opcodes.ALOAD,0));
        pre.add(new FieldInsnNode(Opcodes.GETFIELD,OWNER,"packed","[F"));
        pre.add(new VarInsnNode(Opcodes.ALOAD,0));
        pre.add(new FieldInsnNode(Opcodes.GETFIELD,OWNER,"mat","[F"));
        pre.add(new VarInsnNode(Opcodes.ALOAD,0));
        pre.add(new FieldInsnNode(Opcodes.GETFIELD,OWNER,"vertexCount","I"));
        pre.add(new VarInsnNode(Opcodes.ILOAD,3));
        pre.add(new VarInsnNode(Opcodes.ILOAD,4));
        pre.add(new VarInsnNode(Opcodes.ILOAD,10));
        pre.add(new MethodInsnNode(Opcodes.INVOKESTATIC,PATH,"begin",START,false));
        m.instructions.insertBefore(index,pre);
        m.instructions.remove(index);
        m.maxStack=Math.max(m.maxStack,8);
    }
    private static void opt$compact(ClassNode type,MethodNode packed){
        if (Boolean.getBoolean("htltacz.uniqueMeshes"))return;
        String[] components={"bakedX","bakedY","bakedZ","bakedU","bakedV","bakedNX","bakedNY","bakedNZ"};
        for(String field:components)if(!opt$field(type,field,"[F"))return;
        JumpInsnNode hit=null;
        FieldInsnNode write=null;
        int fields=0;
        for(AbstractInsnNode i=packed.instructions.getFirst();i!=null;i=i.getNext()){
            if(i instanceof JumpInsnNode j && j.getOpcode()==Opcodes.IFNONNULL){if(hit!=null)return;hit=j;}
            if(i instanceof FieldInsnNode f && OWNER.equals(f.owner)){
                if(f.getOpcode()==Opcodes.PUTFIELD && "packed".equals(f.name)){if(write!=null)return;write=f;}
                if(f.getOpcode()==Opcodes.GETFIELD && f.name.startsWith("baked")){
                    if(fields>=components.length || !components[fields++].equals(f.name))return;
                }
            }
        }
        if(hit==null||write==null||fields!=8||!(hit.getPrevious() instanceof VarInsnNode var)
           ||var.getOpcode()!=Opcodes.ALOAD||var.var!=1)return;
        InsnList tryExisting=new InsnList();
        for(String field:components){
            tryExisting.add(new VarInsnNode(Opcodes.ALOAD,0));
            tryExisting.add(new FieldInsnNode(Opcodes.GETFIELD,OWNER,field,"[F"));
        }
        tryExisting.add(new MethodInsnNode(Opcodes.INVOKESTATIC,PATH,"lookup","([F[F[F[F[F[F[F[F)[F",false));
        tryExisting.add(new VarInsnNode(Opcodes.ASTORE,1));
        tryExisting.add(new VarInsnNode(Opcodes.ALOAD,0));
        tryExisting.add(new VarInsnNode(Opcodes.ALOAD,1));
        tryExisting.add(new FieldInsnNode(Opcodes.PUTFIELD,OWNER,"packed","[F"));
        tryExisting.add(new VarInsnNode(Opcodes.ALOAD,1));
        tryExisting.add(new JumpInsnNode(Opcodes.IFNONNULL,hit.label));
        packed.instructions.insert(hit,tryExisting);
        InsnList onCreate=new InsnList();
        onCreate.add(new VarInsnNode(Opcodes.ALOAD,1));
        onCreate.add(new MethodInsnNode(Opcodes.INVOKESTATIC,PATH,"remember","([F)V",false));
        packed.instructions.insert(write,onCreate);
        packed.maxStack=Math.max(packed.maxStack,8);
    }
    public void preApply(String target,ClassNode type,String mixin,IMixinInfo info) {
        if(!"com.htl.taczaddon.mixin.PolyMeshMixin".equals(mixin) ||
           !"com.example.taczmeshloader.core.PolyMesh".equals(target) || !OWNER.equals(type.name)
           || Boolean.getBoolean("htltacz.stockMesh"))return;
        // Match the shipped 0.3.0 CPU layout. Leave any unknown/rewritten path alone.
        if(!opt$field(type,"packed","[F")||!opt$field(type,"mat","[F")||!opt$field(type,"vertexCount","I"))return;
        MethodNode packed=opt$method(type,"packed","()[F",100);
        if(packed==null ||
           opt$method(type,"loadMatrices","(Lcom/mojang/blaze3d/vertex/PoseStack$Pose;)V",115)==null ||
           opt$method(type,"emitFast","(Lcom/mojang/blaze3d/vertex/VertexConsumer;[FIIII)V",219)==null)return;
        MethodNode front=opt$method(type,"compileConsumer",DRAW,62);
        AbstractInsnNode a=opt$start(front,1);
        if(a==null)return;
        // Keep the original control flow, counters and draw callbacks.
        opt$compact(type,packed);
        opt$bind(front,a);
    }
}
