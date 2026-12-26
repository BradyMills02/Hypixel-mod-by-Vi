package vi.modid.client.gui;

import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.state.gui.GuiElementRenderState;
import net.minecraft.client.renderer.state.gui.GuiRenderState;
import org.joml.Matrix3x2f;
import org.joml.Matrix3x2fc;
import org.slf4j.LoggerFactory;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

/** Smooth rounded rectangles, shared by the screens that use them. */
public final class Rounded {
    private Rounded() {}

    // the game keeps these private, and a shape has to be handed over in one piece (see Shape)
    private static final MethodHandle STATE, SCISSOR, PEEK;

    static {
        MethodHandle state = null, scissor = null, peek = null;
        try {
            Field stateField = GuiGraphicsExtractor.class.getDeclaredField("guiRenderState");
            Field scissorField = GuiGraphicsExtractor.class.getDeclaredField("scissorStack");
            Method peekMethod = scissorField.getType().getDeclaredMethod("peek");
            stateField.setAccessible(true);
            scissorField.setAccessible(true);
            peekMethod.setAccessible(true);
            state = MethodHandles.lookup().unreflectGetter(stateField);
            scissor = MethodHandles.lookup().unreflectGetter(scissorField);
            peek = MethodHandles.lookup().unreflect(peekMethod);
        } catch (ReflectiveOperationException | RuntimeException e) {
            LoggerFactory.getLogger("skyhub").warn("Menus will draw the slower way", e);
            state = null;
        }
        STATE = state;
        SCISSOR = scissor;
        PEEK = peek;
    }

    /**
     * All the strips of one rounded rectangle as a single thing to draw. Handing the game each strip on its own
     * (about a hundred per rectangle) makes it compare every one with all the others, which stalls big menus.
     * quads holds left, top, right, bottom, colour for each strip.
     */
    private record Shape(Matrix3x2fc pose, int[] quads, ScreenRectangle scissorArea, ScreenRectangle bounds)
            implements GuiElementRenderState {
        @Override public RenderPipeline pipeline() { return RenderPipelines.GUI; }

        @Override public TextureSetup textureSetup() { return TextureSetup.noTexture(); }

        @Override public void buildVertices(VertexConsumer v) {
            for (int i = 0; i < quads.length; i += 5) {
                int x0 = quads[i], y0 = quads[i + 1], x1 = quads[i + 2], y1 = quads[i + 3], color = quads[i + 4];
                v.addVertexWith2DPose(pose, x0, y0).setColor(color);
                v.addVertexWith2DPose(pose, x0, y1).setColor(color);
                v.addVertexWith2DPose(pose, x1, y1).setColor(color);
                v.addVertexWith2DPose(pose, x1, y0).setColor(color);
            }
        }
    }

    /**
     * A rounded rectangle drawn in real screen pixels, not the chunky GUI ones, with softened edge pixels so the
     * curve has no visible steps.
     */
    public static void fill(GuiGraphicsExtractor g, int x, int y, int w, int h, int radius, int color) {
        int s = Math.max(1, (int) Minecraft.getInstance().getWindow().getGuiScale());
        int left = x * s, top = y * s, pw = w * s, ph = h * s;
        int r = Math.min(radius * s, Math.min(pw, ph) / 2);
        int[] quads = new int[5 * (1 + 6 * Math.max(0, r))];
        int n = quad(quads, 0, left, top + r, left + pw, top + ph - r, color);
        for (int row = 0; row < r; row++) {
            double dy = r - row - 0.5, inset = r - Math.sqrt(r * r - dy * dy);
            int whole = (int) Math.ceil(inset);
            int edge = (int) Math.round((whole - inset) * (color >>> 24)) << 24 | color & 0xFFFFFF;
            for (int k = 0; k < 2; k++) {
                int line = k == 0 ? top + row : top + ph - 1 - row;
                n = quad(quads, n, left + whole, line, left + pw - whole, line + 1, color);
                if (whole > 0) {
                    n = quad(quads, n, left + whole - 1, line, left + whole, line + 1, edge);
                    n = quad(quads, n, left + pw - whole, line, left + pw - whole + 1, line + 1, edge);
                }
            }
        }
        if (n < quads.length) quads = java.util.Arrays.copyOf(quads, n);
        g.pose().pushMatrix();
        g.pose().scale(1f / s, 1f / s);
        submit(g, left, top, pw, ph, quads);
        g.pose().popMatrix();
    }

    private static int quad(int[] quads, int n, int x0, int y0, int x1, int y1, int color) {
        quads[n] = x0;
        quads[n + 1] = y0;
        quads[n + 2] = x1;
        quads[n + 3] = y1;
        quads[n + 4] = color;
        return n + 5;
    }

    private static void submit(GuiGraphicsExtractor g, int x, int y, int w, int h, int[] quads) {
        if (STATE == null) { // the game changed: one plain fill per strip
            for (int i = 0; i < quads.length; i += 5) g.fill(quads[i], quads[i + 1], quads[i + 2], quads[i + 3], quads[i + 4]);
            return;
        }
        try {
            ScreenRectangle scissor = (ScreenRectangle) PEEK.invoke(SCISSOR.invoke(g));
            Matrix3x2f pose = new Matrix3x2f(g.pose());
            ScreenRectangle bounds = new ScreenRectangle(x, y, w, h).transformMaxBounds(pose);
            if (scissor != null) bounds = scissor.intersection(bounds);
            if (bounds == null) return; // wholly scrolled out of view
            ((GuiRenderState) STATE.invoke(g)).addGuiElement(new Shape(pose, quads, scissor, bounds));
        } catch (Throwable e) {
            throw new IllegalStateException(e);
        }
    }
}
