package vi.modid.render;

import com.mojang.renderpearl.api.pipeline.DepthStencilState;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.pipeline.CompareOp;
import com.mojang.blaze3d.vertex.PoseStack;
import net.fabricmc.fabric.api.client.rendering.v1.SubmitRenderPhases;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.feature.TextFeatureRenderer;
import net.minecraft.client.renderer.rendertype.LayeringTransform;
import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.resources.Identifier;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * Tiny world-space drawing helper: see-through lines, boxes and floating labels.
 * Features register a callback with {@link #register(Consumer)} and call the static draw methods
 * on the {@link Frame} they are handed. Everything is drawn through walls unless drawn via {@link Frame#occluded()}.
 */
public final class WorldRender {
    private static final List<Consumer<Frame>> LISTENERS = new ArrayList<>();
    private static RenderPipeline linesEspPipeline;
    private static RenderType linesEsp;
    private static RenderPipeline linesSolidPipeline;
    private static RenderType linesSolid;
    private static RenderType fillEsp;

    private WorldRender() {}

    public static void register(Consumer<Frame> listener) { LISTENERS.add(listener); }

    public static void init() {
        linesEspPipeline = RenderPipelines.register(RenderPipeline.builder(RenderPipelines.LINES_SNIPPET)
                .withColorTargetState(ColorTargetState.DEFAULT)
                .withDepthStencilState(new DepthStencilState(CompareOp.ALWAYS_PASS, false))
                .withLocation("modbyvi/lines_esp")
                .build());
        linesEsp = RenderType.create("modbyvi_lines_esp", RenderSetup.builder(linesEspPipeline)
                .setLayeringTransform(LayeringTransform.VIEW_OFFSET_Z_LAYERING)
                .createRenderSetup());

        // Same lines but depth-tested, so blocks hide them (used where see-through drawing isn't wanted).
        linesSolidPipeline = RenderPipelines.register(RenderPipeline.builder(RenderPipelines.LINES_SNIPPET)
                .withColorTargetState(ColorTargetState.DEFAULT)
                .withLocation("modbyvi/lines_solid")
                .build());
        linesSolid = RenderType.create("modbyvi_lines_solid", RenderSetup.builder(linesSolidPipeline)
                .setLayeringTransform(LayeringTransform.VIEW_OFFSET_Z_LAYERING)
                .createRenderSetup());

        // Filled boxes that show through walls.
        fillEsp = RenderType.create("modbyvi_fill_esp", RenderSetup.builder(RenderPipelines.register(
                RenderPipeline.builder(RenderPipelines.DEBUG_FILLED_SNIPPET)
                        .withColorTargetState(ColorTargetState.DEFAULT)
                        .withDepthStencilState(new DepthStencilState(CompareOp.ALWAYS_PASS, false))
                        .withCull(false)
                        .withLocation("modbyvi/fill_esp")
                        .build())).createRenderSetup());

        LevelRenderEvents.COLLECT_SUBMITS.register(ctx -> {
            if (LISTENERS.isEmpty()) return;
            Minecraft mc = Minecraft.getInstance();
            if (mc.level == null) return;
            Frame f = new Frame(ctx, mc.gameRenderer.mainCamera(), true);
            for (Consumer<Frame> l : LISTENERS) l.accept(f);
        });
    }

    public static final class Frame {
        private final LevelRenderContext ctx;
        private final Camera camera;
        private final boolean seeThrough;
        private Frame occluded;

        Frame(LevelRenderContext ctx, Camera camera, boolean seeThrough) {
            this.ctx = ctx; this.camera = camera; this.seeThrough = seeThrough;
        }

        /** The same frame, but everything drawn through it is hidden behind blocks (no see-through). */
        public Frame occluded() {
            if (!seeThrough) return this;
            if (occluded == null) occluded = new Frame(ctx, camera, false);
            return occluded;
        }

        /** Polyline through the given world-space points. argb colour, width in pixels. */
        public void line(List<Vec3> pts, int argb, float width) {
            if (pts.size() < 2) return;
            Vec3 cam = camera.position();
            PoseStack ps = ctx.poseStack();
            ps.pushPose();
            ps.translate(-cam.x, -cam.y, -cam.z);
            ctx.submitNodeCollector().submitCustomGeometry(ps, seeThrough ? linesEsp : linesSolid, (pose, buf) -> {
                for (int i = 0; i + 1 < pts.size(); i++) {
                    Vec3 a = pts.get(i), b = pts.get(i + 1);
                    float nx = (float) (b.x - a.x), ny = (float) (b.y - a.y), nz = (float) (b.z - a.z);
                    float len = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
                    if (len < 1e-4f) continue;
                    nx /= len; ny /= len; nz /= len;
                    buf.addVertex(pose, (float) a.x, (float) a.y, (float) a.z).setColor(argb).setNormal(pose, nx, ny, nz).setLineWidth(width);
                    buf.addVertex(pose, (float) b.x, (float) b.y, (float) b.z).setColor(argb).setNormal(pose, nx, ny, nz).setLineWidth(width);
                }
            });
            ps.popPose();
        }

        public void line(Vec3 a, Vec3 b, int argb, float width) { line(List.of(a, b), argb, width); }

        /** Wireframe cube centred horizontally on the block at (bx,by,bz), 1 block big. */
        public void blockBox(int bx, int by, int bz, int argb, float width) {
            double x0 = bx, y0 = by, z0 = bz, x1 = bx + 1, y1 = by + 1, z1 = bz + 1;
            Vec3 a = new Vec3(x0, y0, z0), b = new Vec3(x1, y0, z0), c = new Vec3(x1, y0, z1), d = new Vec3(x0, y0, z1);
            Vec3 e = new Vec3(x0, y1, z0), f = new Vec3(x1, y1, z0), g = new Vec3(x1, y1, z1), h = new Vec3(x0, y1, z1);
            line(List.of(a, b, c, d, a), argb, width);
            line(List.of(e, f, g, h, e), argb, width);
            line(a, e, argb, width); line(b, f, argb, width); line(c, g, argb, width); line(d, h, argb, width);
        }

        /** Wireframe box around any bounding box (e.g. an entity's). */
        public void box(AABB bb, int argb, float width) {
            Vec3 a = new Vec3(bb.minX, bb.minY, bb.minZ), b = new Vec3(bb.maxX, bb.minY, bb.minZ);
            Vec3 c = new Vec3(bb.maxX, bb.minY, bb.maxZ), d = new Vec3(bb.minX, bb.minY, bb.maxZ);
            Vec3 e = new Vec3(bb.minX, bb.maxY, bb.minZ), f = new Vec3(bb.maxX, bb.maxY, bb.minZ);
            Vec3 g = new Vec3(bb.maxX, bb.maxY, bb.maxZ), h = new Vec3(bb.minX, bb.maxY, bb.maxZ);
            line(List.of(a, b, c, d, a), argb, width);
            line(List.of(e, f, g, h, e), argb, width);
            line(a, e, argb, width); line(b, f, argb, width); line(c, g, argb, width); line(d, h, argb, width);
        }

        /** Box filled with one solid colour. Always shows through walls. */
        public void solidBox(AABB bb, int argb) {
            float x0 = (float) bb.minX, y0 = (float) bb.minY, z0 = (float) bb.minZ;
            float x1 = (float) bb.maxX, y1 = (float) bb.maxY, z1 = (float) bb.maxZ;
            float[][] corners = {
                    {x0, y0, z0}, {x1, y0, z0}, {x1, y0, z1}, {x0, y0, z1}, // bottom
                    {x0, y1, z0}, {x0, y1, z1}, {x1, y1, z1}, {x1, y1, z0}, // top
                    {x0, y0, z0}, {x0, y1, z0}, {x1, y1, z0}, {x1, y0, z0}, // north
                    {x0, y0, z1}, {x1, y0, z1}, {x1, y1, z1}, {x0, y1, z1}, // south
                    {x0, y0, z0}, {x0, y0, z1}, {x0, y1, z1}, {x0, y1, z0}, // west
                    {x1, y0, z0}, {x1, y1, z0}, {x1, y1, z1}, {x1, y0, z1}, // east
            };
            Vec3 cam = camera.position();
            PoseStack ps = ctx.poseStack();
            ps.pushPose();
            ps.translate(-cam.x, -cam.y, -cam.z);
            ctx.submitNodeCollector().submitCustomGeometry(ps, fillEsp, (pose, buf) -> {
                for (float[] c : corners) buf.addVertex(pose, c[0], c[1], c[2]).setColor(argb);
            });
            ps.popPose();
        }

        /** A flat see-through sheet with these corners, in order around its edge. Always hidden behind blocks. */
        public void quad(Vec3 a, Vec3 b, Vec3 c, Vec3 d, int argb) {
            Vec3 cam = camera.position();
            PoseStack ps = ctx.poseStack();
            ps.pushPose();
            ps.translate(-cam.x, -cam.y, -cam.z);
            ctx.submitNodeCollector().submitCustomGeometry(ps, RenderTypes.debugQuads(), (pose, buf) -> {
                for (Vec3 v : new Vec3[]{a, b, c, d}) buf.addVertex(pose, (float) v.x, (float) v.y, (float) v.z).setColor(argb);
            });
            ps.popPose();
        }

        /** A picture on a flat sheet, seen from both sides. Corners go top left, bottom left, bottom right, top right. Always hidden behind blocks. */
        public void picture(Identifier texture, Vec3 a, Vec3 b, Vec3 c, Vec3 d, int argb) {
            Vec3 cam = camera.position();
            PoseStack ps = ctx.poseStack();
            ps.pushPose();
            ps.translate(-cam.x, -cam.y, -cam.z);
            ctx.submitNodeCollector().submitCustomGeometry(ps, RenderTypes.entityTranslucent(texture), (pose, buf) -> {
                Vec3[] v = {a, b, c, d};
                for (int i = 0; i < 4; i++) {
                    buf.addVertex(pose, (float) v[i].x, (float) v[i].y, (float) v[i].z).setColor(argb)
                            .setUv(i < 2 ? 0 : 1, i == 0 || i == 3 ? 0 : 1).setOverlay(OverlayTexture.NO_OVERLAY)
                            .setLight(15728880).setNormal(pose, 0, 1, 0);
                }
            });
            ps.popPose();
        }

        /** Vertical beam straight up from the block, so it can be seen from far away. */
        public void beam(int bx, int by, int bz, double height, int argb, float width) {
            line(new Vec3(bx + 0.5, by, bz + 0.5), new Vec3(bx + 0.5, by + height, bz + 0.5), argb, width);
        }

        /** Camera-facing text label at a world position (through walls unless this is an occluded() frame). scale ~1 is normal size. */
        public void label(String text, Vec3 pos, float scale, int argb) {
            Minecraft mc = Minecraft.getInstance();
            float s = scale * 0.025f;
            FormattedCharSequence seq = Language.getInstance().getVisualOrder(FormattedText.of(text));
            float xOff = -mc.font.width(text) / 2f;
            Vec3 cam = camera.position();
            Matrix4f m = new Matrix4f(ctx.poseStack().last().pose())
                    .translate((float) (pos.x - cam.x), (float) (pos.y - cam.y), (float) (pos.z - cam.z))
                    .rotate(camera.rotation())
                    .scale(s, -s, s);
            ctx.submitNodeCollector().submitCustom(SubmitRenderPhases.AFTER_TERRAIN,
                    new TextFeatureRenderer.Submit((Matrix4fc) m,
                            seeThrough ? Font.DisplayMode.SEE_THROUGH : Font.DisplayMode.NORMAL, 15728880,
                            new TextFeatureRenderer.Content.Text(xOff, 0f, seq, true, argb, 0, 0)));
        }

        public Vec3 cameraPos() { return camera.position(); }
    }
}
