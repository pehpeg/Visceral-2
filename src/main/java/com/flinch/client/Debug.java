package com.flinch.client;

import com.flinch.FConfig;
import com.flinch.client.Rig.Part;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.entity.Render;
import net.minecraft.client.renderer.entity.RenderLivingBase;
import net.minecraft.command.CommandBase;
import net.minecraft.command.ICommandSender;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityList;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.text.TextComponentString;
import net.minecraftforge.client.event.RenderGameOverlayEvent;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;

import java.io.File;
import java.io.FileWriter;
import java.util.List;
import java.util.Locale;

/**
 * For reporting problems: with debug on, F3 shows how the creature under the crosshair was read (its head, body,
 * arms, legs and chains) and the last hits placed on it. "/flinch report" writes every creature nearby, part by part,
 * to flinch-report.txt in the game folder.
 */
public final class Debug {

    private Debug() {
    }

    static String id(Entity e) {
        ResourceLocation r = EntityList.getKey(e);
        return r == null ? e.getClass().getSimpleName() : r.toString();
    }

    static Rig rigOf(EntityLivingBase e) {
        Render<?> r = Minecraft.getMinecraft().getRenderManager().getEntityRenderObject(e);
        if (!(r instanceof RenderLivingBase)) return null;
        return Rig.of(((RenderLivingBase<?>) r).getMainModel(), e);
    }

    static String describe(EntityLivingBase e) {
        Render<?> r = Minecraft.getMinecraft().getRenderManager().getEntityRenderObject(e);
        if (!(r instanceof RenderLivingBase)) return "not drawn with a model of parts (" + (r == null ? "no renderer" : r.getClass().getSimpleName()) + ")";
        Rig rig = Rig.of(((RenderLivingBase<?>) r).getMainModel(), e);
        if (rig == null) return "no rig: " + Rig.whyNot(((RenderLivingBase<?>) r).getMainModel());
        return rig.summary;
    }

    @SubscribeEvent
    public static void onText(RenderGameOverlayEvent.Text ev) {
        Minecraft mc = Minecraft.getMinecraft();
        if (!FConfig.debug || !mc.gameSettings.showDebugInfo) return;
        List<String> right = ev.getRight();
        right.add("");
        right.add("Flinch" + (Parts.broken() ? ": OFF (error, see log)" : Parts.seen ? "" : ": model hook not active"));
        Entity t = mc.pointedEntity;
        if (t instanceof EntityLivingBase) {
            right.add(id(t) + ": " + describe((EntityLivingBase) t));
            Reaction re = ClientHits.REACTIONS.get(t.getEntityId());
            if (re != null) right.add(String.format(Locale.ROOT, "reacting: lean %.2f %.2f, twist %.2f, feet %.0f%%", re.leanX, re.leanZ, re.twist, re.plantW * 100));
        }
        int n = ClientHits.LOG.size();
        for (int i = Math.max(0, n - 3); i < n; i++) right.add(ClientHits.LOG.get(i));
    }

    /** One creature's parts, one line each. */
    static List<String> parts(EntityLivingBase e) {
        List<String> out = new java.util.ArrayList<>();
        Rig rig = rigOf(e);
        if (rig == null) return out;
        for (Part p : rig.parts) {
            out.add(String.format(Locale.ROOT, "  %-28s %-6s%s joint %.1f %.1f %.1f  size %.0f  length %.1f%s",
                    (p.parent == null ? "" : "  ") + p.name, p.role.name().toLowerCase(), p.leader != null ? " (follows " + p.leader.name + ")" : "",
                    p.pivot[0], p.pivot[1], p.pivot[2], p.vol, p.length, p.role == Rig.Role.LEG ? " step group " + p.group : ""));
        }
        return out;
    }

    /** Every creature within 32 blocks, part by part. */
    static File report() throws Exception {
        Minecraft mc = Minecraft.getMinecraft();
        File f = new File(mc.gameDir, "flinch-report.txt");
        try (FileWriter w = new FileWriter(f)) {
            w.write("Flinch report\n\n");
            for (Entity e : mc.world.loadedEntityList) {
                if (!(e instanceof EntityLivingBase) || e.getDistanceSq(mc.player) > 32 * 32) continue;
                w.write(id(e) + " (" + e.getName() + "): " + describe((EntityLivingBase) e) + "\n");
                for (String line : parts((EntityLivingBase) e)) w.write(line + "\n");
            }
            w.write("\nLast hits:\n");
            for (String s : ClientHits.LOG) w.write("  " + s + "\n");
        }
        return f;
    }

    public static final class Command extends CommandBase {
        @Override
        public String getName() {
            return "flinch";
        }

        @Override
        public String getUsage(ICommandSender sender) {
            return "/flinch report | debug";
        }

        @Override
        public int getRequiredPermissionLevel() {
            return 0;
        }

        @Override
        public boolean checkPermission(MinecraftServer server, ICommandSender sender) {
            return true;
        }

        @Override
        public void execute(MinecraftServer server, ICommandSender sender, String[] args) {
            if (args.length > 0 && args[0].equalsIgnoreCase("debug")) {
                FConfig.debug = !FConfig.debug;
                sender.sendMessage(new TextComponentString("Flinch debug " + (FConfig.debug ? "on (look at a creature with F3 open)" : "off")));
                return;
            }
            try {
                File f = report();
                sender.sendMessage(new TextComponentString("Flinch report written to " + f.getAbsolutePath()));
            } catch (Exception ex) {
                sender.sendMessage(new TextComponentString("Flinch report failed: " + ex));
            }
        }
    }
}
