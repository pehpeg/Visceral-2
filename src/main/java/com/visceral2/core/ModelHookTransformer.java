package com.visceral2.core;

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
 * Adds a call at the start and before each return of ModelRenderer.render(float) and
 * renderWithRotation(float): Hooks.pre(this, scale) and Hooks.post(this, scale). No branches are
 * added, so the method's stack frames stay valid. If anything doesn't look as expected the class is
 * left untouched (hit reactions and cuts are then just not drawn on living creatures).
 */
public class ModelHookTransformer implements IClassTransformer {
    private static final Logger LOG = LogManager.getLogger("visceral2");
    private static final String TARGET = "net.minecraft.client.model.ModelRenderer";
    private static final String HOOKS = "com/visceral2/client/Hooks";
    private static final String MR = "net/minecraft/client/model/ModelRenderer";

    @Override
    public byte[] transform(String name, String transformedName, byte[] basicClass) {
        if (basicClass == null || !TARGET.equals(transformedName)) return basicClass;
        try {
            ClassNode cn = new ClassNode();
            new ClassReader(basicClass).accept(cn, 0);
            int done = 0;
            for (MethodNode m : cn.methods) {
                if (!"(F)V".equals(m.desc)) continue;
                boolean render = m.name.equals("render") || m.name.equals("func_78785_a");
                boolean withRot = m.name.equals("renderWithRotation") || m.name.equals("func_78791_b");
                if (!render && !withRot) continue;
                InsnList head = new InsnList();
                head.add(new VarInsnNode(Opcodes.ALOAD, 0));
                head.add(new VarInsnNode(Opcodes.FLOAD, 1));
                head.add(new MethodInsnNode(Opcodes.INVOKESTATIC, HOOKS, "pre", "(L" + MR + ";F)V", false));
                m.instructions.insert(head);
                for (AbstractInsnNode n = m.instructions.getFirst(); n != null; n = n.getNext()) {
                    if (n.getOpcode() == Opcodes.RETURN) {
                        InsnList tail = new InsnList();
                        tail.add(new VarInsnNode(Opcodes.ALOAD, 0));
                        tail.add(new VarInsnNode(Opcodes.FLOAD, 1));
                        tail.add(new MethodInsnNode(Opcodes.INVOKESTATIC, HOOKS, "post", "(L" + MR + ";F)V", false));
                        m.instructions.insertBefore(n, tail);
                    }
                }
                done++;
            }
            if (done == 0) {
                LOG.warn("Visceral 2: ModelRenderer.render not found; hit reactions and cuts on living creatures are off");
                return basicClass;
            }
            ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
            cn.accept(cw);
            LOG.info("Visceral 2: hooked {} ModelRenderer method(s)", done);
            return cw.toByteArray();
        } catch (Throwable t) {
            LOG.error("Visceral 2: couldn't hook ModelRenderer; hit reactions and cuts on living creatures are off", t);
            return basicClass;
        }
    }
}
