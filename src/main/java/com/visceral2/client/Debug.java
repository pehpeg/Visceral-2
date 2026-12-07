package com.visceral2.client;

import com.visceral2.V2Config;
import com.visceral2.Visceral2;
import com.visceral2.common.Gore;
import com.visceral2.server.CorpsePart;
import com.visceral2.server.EntityCorpse;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.RenderGlobal;
import net.minecraft.client.renderer.entity.Render;
import net.minecraft.command.CommandBase;
import net.minecraft.command.ICommandSender;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.RayTraceResult;
import net.minecraft.util.text.TextComponentString;
import net.minecraft.util.text.event.ClickEvent;
import net.minecraftforge.client.event.RenderGameOverlayEvent;
import net.minecraftforge.fml.common.Loader;
import net.minecraftforge.fml.common.ModContainer;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;

import java.io.File;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Date;
import java.util.Deque;
import java.util.List;

/**
 * For reporting problems: with visuals.debug on, F3 shows what Visceral 2 is doing (counts, the last
 * hit, the part you're aiming at) and the world shows the boxes it works with. "/visceral2 report"
 * writes everything about the creature or body you're looking at, recent events and errors, and your
 * mod list into visceral2-report.txt.
 */
public final class Debug {
    private Debug() {}

    private static final Deque<String> EVENTS = new ArrayDeque<>();
    private static final Deque<String> ERRORS = new ArrayDeque<>();
    static String lastHit = "-";
    static long frameNanos;

    static boolean on() {
        return V2Config.visuals.debug;
    }

    static void event(String s) {
        synchronized (EVENTS) {
            EVENTS.addLast(new SimpleDateFormat("HH:mm:ss").format(new Date()) + " " + s);
            while (EVENTS.size() > 80) EVENTS.removeFirst();
        }
        if (on()) Visceral2.LOG.info("[v2 debug] {}", s);
    }

    static void error(String what, Throwable t) {
        StringWriter sw = new StringWriter();
        t.printStackTrace(new PrintWriter(sw));
        String st = sw.toString();
        if (st.length() > 1500) st = st.substring(0, 1500);
        synchronized (ERRORS) {
            ERRORS.addLast(new SimpleDateFormat("HH:mm:ss").format(new Date()) + " " + what + ": " + st);
            while (ERRORS.size() > 20) ERRORS.removeFirst();
        }
    }

    // ------------------------------------------------------------------ F3

    @SubscribeEvent
    public static void onText(RenderGameOverlayEvent.Text e) {
        Minecraft mc = Minecraft.getMinecraft();
        if (!on() || !mc.gameSettings.showDebugInfo || mc.world == null) return;
        List<String> l = e.getRight();
        l.add("");
        l.add("§c[Visceral 2]§r debug on");
        l.add(String.format("bodies %d, loose parts %d, stains %d, drops %d", ClientGore.BODIES.size(), gibs(), Blood.stains(), Blood.DROPS.size()));
        l.add(String.format("creatures with gore %d, gore frame %.2f ms", ClientGore.LIVING.size(), frameNanos / 1e6));
        l.add("last hit: " + lastHit);
        l.add("aiming: " + aiming());
        l.add("/visceral2 report: write a report");
    }

    private static int gibs() {
        int n = 0;
        for (Entity e : Minecraft.getMinecraft().world.loadedEntityList) if (e instanceof EntityGib) n++;
        return n;
    }

    private static String aiming() {
        Minecraft mc = Minecraft.getMinecraft();
        RayTraceResult r = mc.objectMouseOver;
        if (r == null || r.entityHit == null) return "-";
        Entity t = r.entityHit;
        String part = Aim.lastEntity == t.getEntityId() || (t instanceof CorpsePart && Aim.lastEntity == ((CorpsePart) t).body.getEntityId())
                ? Aim.lastDescription : "?";
        return name(t instanceof CorpsePart ? ((CorpsePart) t).body : t) + " " + part;
    }

    static String name(Entity e) {
        if (e instanceof EntityCorpse) return "body of " + ((EntityCorpse) e).sourceId;
        String id = Gore.id(e);
        return (id == null ? e.getClass().getSimpleName() : id) + "#" + e.getEntityId();
    }

    // ------------------------------------------------------------------ boxes in the world

    static void renderWorld(float pt, double cx, double cy, double cz) {
        if (!on()) return;
        Minecraft mc = Minecraft.getMinecraft();
        GlStateManager.disableTexture2D();
        GlStateManager.disableLighting();
        GlStateManager.disableDepth();
        GlStateManager.glLineWidth(2f);
        // the part under the crosshair
        if (Aim.lastBox != null) RenderGlobal.drawSelectionBoundingBox(Aim.lastBox.offset(-cx, -cy, -cz), 1f, 1f, 0f, 1f);
        // ragdoll parts and their joints
        for (ClientGore.BodyState bs : ClientGore.BODIES.values()) {
            if (bs.rd == null) continue;
            for (Ragdoll.Body b : bs.rd.bodies) {
                float r = b.part == null ? 1f : b.part.role == Gore.HEAD ? 1f : 0.2f, g = b.part != null && b.part.role == Gore.LIMB ? 1f : 0.5f, bl = b.part != null && b.part.role == Gore.CORE ? 1f : 0.3f;
                RenderGlobal.drawSelectionBoundingBox(b.box().offset(-cx, -cy, -cz), r, g, bl, b.part != null && bs.rd.asleep ? 0.4f : 1f);
            }
            for (Ragdoll.Joint j : bs.rd.joints) {
                double[] p = j.a.worldPoint(j.ra);
                RenderGlobal.drawSelectionBoundingBox(new AxisAlignedBB(p[0] - 0.03, p[1] - 0.03, p[2] - 0.03, p[0] + 0.03, p[1] + 0.03, p[2] + 0.03).offset(-cx, -cy, -cz), 1f, 0f, 0f, 1f);
            }
        }
        GlStateManager.enableDepth();
        GlStateManager.enableTexture2D();
        GlStateManager.enableLighting();
    }

    // ------------------------------------------------------------------ the report

    public static class Command extends CommandBase {
        @Override
        public String getName() {
            return "visceral2";
        }

        @Override
        public String getUsage(ICommandSender s) {
            return "/visceral2 report | /visceral2 debug";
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
            if (args.length >= 1 && args[0].equalsIgnoreCase("debug")) {
                V2Config.visuals.debug = !V2Config.visuals.debug;
                net.minecraftforge.common.config.ConfigManager.sync(Visceral2.MODID, net.minecraftforge.common.config.Config.Type.INSTANCE);
                sender.sendMessage(new TextComponentString("[Visceral 2] debug " + (V2Config.visuals.debug ? "on (F3 shows it)" : "off")));
                return;
            }
            File f = write();
            TextComponentString t = new TextComponentString("[Visceral 2] report written: " + (f == null ? "failed (see the log)" : f.getName()) + " (click to open)");
            if (f != null) t.getStyle().setClickEvent(new ClickEvent(ClickEvent.Action.OPEN_FILE, f.getAbsolutePath()));
            sender.sendMessage(t);
        }
    }

    static File write() {
        Minecraft mc = Minecraft.getMinecraft();
        File f = new File(mc.gameDir, "visceral2-report.txt");
        try (PrintWriter w = new PrintWriter(f, "UTF-8")) {
            w.println("Visceral 2 " + Visceral2.VERSION + " report, " + new Date());
            w.println("single player: " + mc.isSingleplayer() + ", hook installed: " + Hooks.installed());
            w.println();
            w.println("== what you're looking at");
            RayTraceResult r = mc.objectMouseOver;
            Entity t = r == null ? null : r.entityHit;
            if (t instanceof CorpsePart) t = ((CorpsePart) t).body;
            if (t == null) w.println("nothing (look at a creature or a body and run it again)");
            else describe(w, t);
            w.println();
            w.println("== counts");
            w.println("bodies " + ClientGore.BODIES.size() + ", loose parts " + gibs() + ", stains " + Blood.stains() + ", drops " + Blood.DROPS.size());
            w.println("last hit: " + lastHit);
            w.println();
            w.println("== recent events");
            synchronized (EVENTS) { for (String s : EVENTS) w.println(s); }
            w.println();
            w.println("== errors");
            synchronized (ERRORS) { for (String s : ERRORS) w.println(s); }
            w.println();
            w.println("== settings");
            w.println("gameplay: harvestBodies=" + V2Config.gameplay.harvestBodies + " bodies=" + V2Config.gameplay.bodies + " bodySeconds=" + V2Config.gameplay.bodySeconds
                    + " limbDamage=" + V2Config.gameplay.limbDamage + " headDamage=" + V2Config.gameplay.headDamage);
            w.println("visuals: bloodAmount=" + V2Config.visuals.bloodAmount + " hitReactions=" + V2Config.visuals.hitReactions + " gibSeconds=" + V2Config.visuals.gibSeconds);
            w.println();
            w.println("== mods");
            for (ModContainer m : Loader.instance().getActiveModList()) w.println(m.getModId() + " " + m.getVersion());
            return f;
        } catch (Throwable ex) {
            Visceral2.LOG.error("Visceral 2: couldn't write the report", ex);
            return null;
        }
    }

    private static void describe(PrintWriter w, Entity t) {
        w.println(name(t) + " class " + t.getClass().getName() + " size " + t.width + "x" + t.height);
        if (t instanceof EntityCorpse) {
            EntityCorpse c = (EntityCorpse) t;
            ClientGore.BodyState bs = ClientGore.BODIES.get(c.getEntityId());
            w.println("source " + c.sourceId + ", severs " + c.severs.size() + ", age " + c.age + "/" + c.maxAge);
            if (bs == null) w.println("not built");
            else if (bs.rd == null) w.println("no ragdoll (" + bs.why + ")");
            else {
                w.println("ragdoll: " + bs.rd.bodies.size() + " parts, " + bs.rd.joints.size() + " joints, asleep " + bs.rd.asleep + ", texture " + bs.rd.tex + ", " + bs.why);
                for (Ragdoll.Body b : bs.rd.bodies) {
                    w.println(String.format("  part %s role %s at (%.2f %.2f %.2f) half (%.2f %.2f %.2f) cut %s crushed %s rigid %s",
                            b.part == null ? "-" : String.valueOf(b.part.index), b.part == null ? "-" : String.valueOf(b.part.role),
                            b.x[0], b.x[1], b.x[2], b.half[0], b.half[1], b.half[2], b.keep != null, b.crushed, b.rigid != null));
                }
            }
            return;
        }
        if (!(t instanceof EntityLivingBase)) return;
        EntityLivingBase e = (EntityLivingBase) t;
        Render<?> rr = mc().getRenderManager().getEntityRenderObject(e);
        w.println("renderer " + (rr == null ? "none" : rr.getClass().getName()) + ", model " + (Rig.renderer(e) == null ? "-" : Rig.renderer(e).getMainModel().getClass().getName()));
        w.println("texture " + Rig.texture(e) + ", blood " + BloodType.of(e));
        Rig rig = Rig.of(e);
        if (rig == null) { w.println("rig: none (" + Rig.whyNot(e) + ")"); return; }
        w.println("rig: " + rig.parts.size() + " parts, body " + rig.core + ", head " + rig.head);
        for (Rig.Part p : rig.parts) {
            w.println(String.format("  part %d role %d side %d upper %s parent %d roots %d size (%.0f %.0f %.0f)px rest (%.2f %.2f %.2f)",
                    p.index, p.role, p.side, p.upper, p.parent, p.roots.size(), p.maxP[0] - p.minP[0], p.maxP[1] - p.minP[1], p.maxP[2] - p.minP[2],
                    p.restLocal[0], p.restLocal[1], p.restLocal[2]));
        }
        ClientGore.Living L = ClientGore.LIVING.get(e.getEntityId());
        if (L != null) w.println("cuts " + L.cuts.size() + ", crushed " + L.crushed);
    }

    private static Minecraft mc() {
        return Minecraft.getMinecraft();
    }
}
