package com.flinch.core;

import net.minecraft.launchwrapper.IClassTransformer;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;

/**
 * ModelRenderer draws every part of every creature model, vanilla and modded. Three of its methods get a call to
 * com.flinch.client.Parts on the way in and before every return:
 * render(float) [kind 0], renderWithRotation(float) [kind 1] and postRender(float) [kind 2, used to hold items and
 * armour on a part]. With those, a part can be turned a little while it's drawn and put back right after. Nothing
 * else in the class changes; if the methods aren't found the class is left as it is.
 */
public class PartHook implements IClassTransformer {

    private static final Logger LOG = LogManager.getLogger("flinch");
    private static final String TARGET = "net.minecraft.client.model.ModelRenderer";
    private static final String PARTS = "com/flinch/client/Parts";
    private static final String MR = "net/minecraft/client/model/ModelRenderer";
    /** ModelRenderer and every subclass seen so far (a superclass always loads before its subclasses) */
    private static final java.util.Set<String> FAMILY = java.util.Collections.synchronizedSet(new java.util.HashSet<>(java.util.Collections.singleton(MR)));

    @Override
    public byte[] transform(String name, String transformedName, byte[] bytes) {
        if (bytes == null) return bytes;
        boolean base = TARGET.equals(transformedName);
        if (!base) {
            // a model part class of some mod that draws its own way (overrides render): hook its methods too
            try {
                ClassReader cr = new ClassReader(bytes);
                if (!FAMILY.contains(cr.getSuperName())) return bytes;
                FAMILY.add(cr.getClassName());
            } catch (Throwable t) {
                return bytes;
            }
        }
        try {
            ClassNode cn = new ClassNode();
            new ClassReader(bytes).accept(cn, 0);
            int hooked = 0;
            for (MethodNode m : cn.methods) {
                if (!"(F)V".equals(m.desc)) continue;
                int kind;
                if (m.name.equals("render") || m.name.equals("func_78785_a")) kind = 0;
                else if (m.name.equals("renderWithRotation") || m.name.equals("func_78791_b")) kind = 1;
                else if (m.name.equals("postRender") || m.name.equals("func_78794_c")) kind = 2;
                else continue;
                m.instructions.insert(call("enter", kind));
                for (AbstractInsnNode n = m.instructions.getFirst(); n != null; n = n.getNext()) {
                    if (n.getOpcode() == Opcodes.RETURN) m.instructions.insertBefore(n, call("leave", kind));
                }
                hooked++;
            }
            if (hooked == 0) {
                if (base) LOG.warn("Flinch: ModelRenderer's drawing methods weren't found; creatures won't react");
                return bytes;
            }
            ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
            cn.accept(cw);
            LOG.info("Flinch: hooked {} drawing method(s) of {}", hooked, transformedName);
            return cw.toByteArray();
        } catch (Throwable t) {
            LOG.error("Flinch: couldn't hook ModelRenderer; creatures won't react", t);
            return bytes;
        }
    }

    private static InsnList call(String method, int kind) {
        InsnList l = new InsnList();
        l.add(new VarInsnNode(Opcodes.ALOAD, 0));
        l.add(new VarInsnNode(Opcodes.FLOAD, 1));
        l.add(kind == 0 ? new InsnNode(Opcodes.ICONST_0) : kind == 1 ? new InsnNode(Opcodes.ICONST_1) : new InsnNode(Opcodes.ICONST_2));
        l.add(new MethodInsnNode(Opcodes.INVOKESTATIC, PARTS, method, "(L" + MR + ";FI)V", false));
        return l;
    }
}
