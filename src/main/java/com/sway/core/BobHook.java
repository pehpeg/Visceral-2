package com.sway.core;

import net.minecraft.launchwrapper.IClassTransformer;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FrameNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.tree.LabelNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;

/**
 * EntityRenderer.applyBobbing (the view bobbing, used for both the world and the hand) starts with:
 * if (Cam.bob(partialTicks)) return;
 * so Sway's smooth bobbing replaces vanilla's when it's on, and vanilla's runs untouched when it's off.
 */
public class BobHook implements IClassTransformer {

    private static final Logger LOG = LogManager.getLogger("sway");

    @Override
    public byte[] transform(String name, String transformedName, byte[] bytes) {
        if (bytes == null || !"net.minecraft.client.renderer.EntityRenderer".equals(transformedName)) return bytes;
        try {
            ClassNode cn = new ClassNode();
            new ClassReader(bytes).accept(cn, 0);
            for (MethodNode m : cn.methods) {
                if (!"(F)V".equals(m.desc) || !(m.name.equals("applyBobbing") || m.name.equals("func_78475_f"))) continue;
                InsnList l = new InsnList();
                LabelNode go = new LabelNode();
                l.add(new VarInsnNode(Opcodes.FLOAD, 1));
                l.add(new MethodInsnNode(Opcodes.INVOKESTATIC, "com/sway/client/Cam", "bob", "(F)Z", false));
                l.add(new JumpInsnNode(Opcodes.IFEQ, go));
                l.add(new InsnNode(Opcodes.RETURN));
                l.add(go);
                l.add(new FrameNode(Opcodes.F_SAME, 0, null, 0, null));
                m.instructions.insert(l);
                ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
                cn.accept(cw);
                LOG.info("Sway: smooth view bobbing hooked in");
                return cw.toByteArray();
            }
            LOG.warn("Sway: the view bobbing method wasn't found; vanilla bobbing stays (the other effects still work)");
        } catch (Throwable t) {
            LOG.error("Sway: couldn't hook view bobbing; vanilla bobbing stays", t);
        }
        return bytes;
    }
}
