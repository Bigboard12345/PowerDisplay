package com.powerdisplay.client;

import com.cinemamod.mcef.MCEFBrowser;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.*;
import com.powerdisplay.block.DisplayBlock;
import com.powerdisplay.block.DisplayBlockEntity;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.AABB;
import org.joml.Matrix4f;

public class DisplayRenderer implements BlockEntityRenderer<DisplayBlockEntity> {

    private static final float BEZEL = (float) DisplayInteractionMath.BEZEL;
    private static final float SURFACE_OFFSET = 0.004f;

    public DisplayRenderer(BlockEntityRendererProvider.Context context) {
    }

    @Override
    public boolean shouldRenderOffScreen(DisplayBlockEntity be) {
        return be.isController() && (be.getScreenWidth() > 1 || be.getScreenHeight() > 1);
    }

    @Override
    public AABB getRenderBoundingBox(DisplayBlockEntity be) {
        if (!be.isController() || !be.getBlockState().hasProperty(DisplayBlock.HORIZONTAL_FACING)) {
            return new AABB(be.getBlockPos());
        }
        BlockPos origin = be.getBlockPos();
        Direction facing = be.getFacing();
        Direction right = DisplayBlock.screenRight(facing);
        BlockPos farCorner = origin
                .relative(right, Math.max(0, be.getScreenWidth() - 1))
                .above(Math.max(0, be.getScreenHeight() - 1));
        return AABB.encapsulatingFullBlocks(origin, farCorner).inflate(0.25);
    }

    @Override
    public void render(DisplayBlockEntity be, float partialTick, PoseStack poseStack,
                       MultiBufferSource bufferSource, int packedLight, int packedOverlay) {
        if (!be.isController() || be.getLevel() == null || !be.getBlockState().hasProperty(DisplayBlock.HORIZONTAL_FACING)) {
            return;
        }

        Direction facing = be.getFacing();
        int width = be.getScreenWidth();
        int height = be.getScreenHeight();

        poseStack.pushPose();

        // Transform local coordinates so (0, 0, 0) is bottom-left of the front face,
        // +X is screen-right, +Y is screen-up, +Z points outward toward the viewer!
        switch (facing) {
            case SOUTH -> poseStack.translate(0.0, 0.0, 1.0 + SURFACE_OFFSET);
            case NORTH -> {
                poseStack.translate(1.0, 0.0, -SURFACE_OFFSET);
                poseStack.mulPose(com.mojang.math.Axis.YP.rotationDegrees(180f));
            }
            case EAST -> {
                poseStack.translate(1.0 + SURFACE_OFFSET, 0.0, 1.0);
                poseStack.mulPose(com.mojang.math.Axis.YP.rotationDegrees(90f));
            }
            case WEST -> {
                poseStack.translate(-SURFACE_OFFSET, 0.0, 0.0);
                poseStack.mulPose(com.mojang.math.Axis.YP.rotationDegrees(-90f));
            }
            default -> {}
        }

        Matrix4f mat = poseStack.last().pose();

        // 1. Sleek unified outer bezel covering the seam between multiblock tiles
        drawColoredQuad(mat, 0f, 0f, width, height, 0.0f, 22, 24, 30, 255);

        float x0 = BEZEL;
        float y0 = BEZEL;
        float x1 = width - BEZEL;
        float y1 = height - BEZEL;

        // 2. Active screen surface
        if (be.isVirtual()) {
            renderPonderScreen(mat, be, x0, y0, x1, y1);
        } else if (be.isScreenPowered()) {
            MCEFBrowser browser = BrowserManager.getOrCreate(be);
            int texId = (browser != null && browser.getRenderer() != null)
                    ? browser.getRenderer().getTextureID() : 0;
            if (texId != 0) {
                drawBrowserTexture(mat, texId, x0, y0, x1, y1, 0.002f);
            } else {
                // MCEF still initializing Chromium
                drawColoredQuad(mat, x0, y0, x1, y1, 0.002f, 18, 28, 42, 255);
                float barW = (x1 - x0) * 0.45f;
                float cx = (x0 + x1) * 0.5f;
                float cy = (y0 + y1) * 0.5f;
                drawColoredQuad(mat, cx - barW * 0.5f, cy - 0.04f, cx + barW * 0.5f, cy + 0.04f,
                        0.003f, 60, 175, 255, 255);
            }

            // 3. Virtual mouse cursor overlay (local bare-hand, local Control Mode, or remote multiplayer cursor!)
            ControlModeManager.CursorOverlay cursor = ControlModeManager.getCursorOverlayForDisplay(be.getBlockPos());
            if (cursor != null) {
                renderCursor(mat, x0, y0, x1, y1, (float) cursor.u(), (float) cursor.v(),
                        cursor.isLocalControl(), cursor.isRemote());
            }
        } else {
            // Unpowered / Undervoltage / Overvoltage dark glass state
            int r = 10, g = 12, b = 16;
            if (be.getPowerStatus() == DisplayBlockEntity.PowerStatus.OVERVOLTAGE) {
                long pulse = (System.currentTimeMillis() / 150L) % 2L;
                r = pulse == 0 ? 140 : 40;
                g = 12;
                b = 12;
            } else if (be.getPowerStatus() == DisplayBlockEntity.PowerStatus.UNDERVOLTAGE) {
                r = 35;
                g = 28;
                b = 12;
            }
            drawColoredQuad(mat, x0, y0, x1, y1, 0.002f, r, g, b, 255);
        }

        // 4. Tiny corner power LED on bottom-right bezel
        int ledR, ledG, ledB;
        switch (be.getPowerStatus()) {
            case POWERED -> { ledR = 46; ledG = 230; ledB = 110; }
            case STANDBY -> { ledR = 55; ledG = 140; ledB = 230; }
            case UNDERVOLTAGE -> { ledR = 250; ledG = 190; ledB = 40; }
            case OVERVOLTAGE -> { ledR = 255; ledG = 45; ledB = 45; }
            default -> { ledR = 90; ledG = 25; ledB = 25; }
        }
        if (be.isVirtual() && be.isScreenPowered()) {
            ledR = 46; ledG = 230; ledB = 110;
        }
        drawColoredQuad(mat, width - 0.09f, 0.015f, width - 0.03f, 0.045f, 0.003f, ledR, ledG, ledB, 255);

        poseStack.popPose();
    }

    private void renderPonderScreen(Matrix4f mat, DisplayBlockEntity be, float x0, float y0, float x1, float y1) {
        if (!be.isScreenPowered()) {
            if (be.getPowerStatus() == DisplayBlockEntity.PowerStatus.OVERVOLTAGE) {
                drawColoredQuad(mat, x0, y0, x1, y1, 0.002f, 150, 22, 22, 255);
            } else {
                drawColoredQuad(mat, x0, y0, x1, y1, 0.002f, 12, 14, 18, 255);
            }
            return;
        }
        // Stylized live browser mockup for Create Ponder scenes!
        float w = x1 - x0;
        float h = y1 - y0;
        // Webpage background
        drawColoredQuad(mat, x0, y0, x1, y1, 0.002f, 240, 245, 252, 255);
        // Browser top toolbar
        float barH = Math.min(0.18f, h * 0.16f);
        drawColoredQuad(mat, x0, y1 - barH, x1, y1, 0.003f, 34, 48, 68, 255);
        // URL address pill
        drawColoredQuad(mat, x0 + w * 0.14f, y1 - barH * 0.78f, x1 - w * 0.08f, y1 - barH * 0.22f,
                0.004f, 220, 232, 245, 255);
        // Accent hero banner
        drawColoredQuad(mat, x0 + w * 0.08f, y0 + h * 0.48f, x1 - w * 0.08f, y1 - barH - h * 0.08f,
                0.003f, 45, 130, 215, 255);
        // Content cards
        drawColoredQuad(mat, x0 + w * 0.08f, y0 + h * 0.12f, x0 + w * 0.46f, y0 + h * 0.40f,
                0.003f, 200, 212, 228, 255);
        drawColoredQuad(mat, x0 + w * 0.54f, y0 + h * 0.12f, x1 - w * 0.08f, y0 + h * 0.40f,
                0.003f, 200, 212, 228, 255);
    }

    private void renderCursor(Matrix4f mat, float x0, float y0, float x1, float y1,
                              float u, float v, boolean inControlMode, boolean isRemote) {
        float cx = x0 + u * (x1 - x0);
        float cy = y1 - v * (y1 - y0);
        float size = 0.045f;

        // Outer black outline
        drawColoredQuad(mat, cx - size * 0.25f, cy - size, cx + size * 0.85f, cy + size * 0.15f,
                0.006f, 10, 10, 10, 230);
        // Inner bright cursor (cyan in local Control Mode, amber for remote player, white for bare-hand)
        int cr = isRemote ? 255 : (inControlMode ? 80 : 255);
        int cg = isRemote ? 180 : (inControlMode ? 235 : 255);
        int cb = isRemote ? 60 : 255;
        drawColoredQuad(mat, cx - size * 0.12f, cy - size * 0.82f, cx + size * 0.68f, cy + size * 0.04f,
                0.007f, cr, cg, cb, 255);
    }

    private static void drawBrowserTexture(Matrix4f mat, int textureId,
                                           float x0, float y0, float x1, float y1, float z) {
        RenderSystem.enableDepthTest();
        RenderSystem.depthMask(true);
        RenderSystem.disableBlend();
        RenderSystem.setShaderColor(1f, 1f, 1f, 1f);
        RenderSystem.setShader(GameRenderer::getPositionTexColorShader);
        RenderSystem.setShaderTexture(0, textureId);

        Tesselator tesselator = Tesselator.getInstance();
        BufferBuilder buf = tesselator.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
        // Top-left -> bottom-left -> bottom-right -> top-right (CCW facing +Z)
        buf.addVertex(mat, x0, y1, z).setUv(0f, 0f).setColor(255, 255, 255, 255);
        buf.addVertex(mat, x0, y0, z).setUv(0f, 1f).setColor(255, 255, 255, 255);
        buf.addVertex(mat, x1, y0, z).setUv(1f, 1f).setColor(255, 255, 255, 255);
        buf.addVertex(mat, x1, y1, z).setUv(1f, 0f).setColor(255, 255, 255, 255);
        BufferUploader.drawWithShader(buf.buildOrThrow());
        RenderSystem.bindTexture(0);
    }

    private static void drawColoredQuad(Matrix4f mat, float x0, float y0, float x1, float y1,
                                        float z, int r, int g, int b, int a) {
        RenderSystem.enableDepthTest();
        RenderSystem.depthMask(true);
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.setShaderColor(1f, 1f, 1f, 1f);
        RenderSystem.setShader(GameRenderer::getPositionColorShader);

        Tesselator tesselator = Tesselator.getInstance();
        BufferBuilder buf = tesselator.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        buf.addVertex(mat, x0, y1, z).setColor(r, g, b, a);
        buf.addVertex(mat, x0, y0, z).setColor(r, g, b, a);
        buf.addVertex(mat, x1, y0, z).setColor(r, g, b, a);
        buf.addVertex(mat, x1, y1, z).setColor(r, g, b, a);
        BufferUploader.drawWithShader(buf.buildOrThrow());
        RenderSystem.disableBlend();
    }
}
