package com.powerdisplay.client;

import com.cinemamod.mcef.MCEF;
import com.cinemamod.mcef.MCEFBrowser;
import com.powerdisplay.PowerDisplayConfig;
import com.powerdisplay.PowerDisplayMod;
import com.powerdisplay.block.DisplayBlockEntity;
import com.powerdisplay.compat.SableCompat;
import com.powerdisplay.network.DisplayUrlSyncPayload;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.network.PacketDistributor;
import org.cef.browser.CefFrame;
import org.jetbrains.annotations.Nullable;

import java.util.Iterator;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.Vector;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Manages client-side MCEF Chromium browser instances with:
 * - 1-chunk (16-block) proximity activation & auto-sleep (closes Chromium when player leaves range).
 * - Hard anti-spam cap on simultaneous active browsers (keeps closest displays alive).
 * - 3D distance-attenuated audio (full volume <= 3m, smooth quadratic rolloff to silent at 16m)
 *   combined with per-display volume setting and Minecraft's master sound volume.
 */
public final class BrowserManager {
    private static final double FULL_AUDIO_DISTANCE = 3.0;
    private static final long OUT_OF_RANGE_GRACE_MS = 1_500L;
    private static final long UNPOWERED_CLOSE_GRACE_MS = 1_500L;
    private static final long URL_POLL_INTERVAL_MS = 1_000L;
    private static final long AUDIO_SYNC_INTERVAL_MS = 200L;

    // Lightweight JS volume controller injected across main frame & iframes (zero CORS issues, works on YouTube/Twitch/HTML5)
    private static final String AUDIO_HOOK_JS_TEMPLATE =
            "(function(v){" +
            "window.__pdVol=v;" +
            "if(!window.__pdApplyVol){" +
            "  window.__pdApplyVol=function(){" +
            "    var vol=Math.max(0,Math.min(1,window.__pdVol||0));" +
            "    var muted=vol<=0.002;" +
            "    var visit=function(root){" +
            "      if(!root||!root.querySelectorAll)return;" +
            "      var els=root.querySelectorAll('video,audio');" +
            "      for(var i=0;i<els.length;i++){" +
            "        var e=els[i];" +
            "        try{" +
            "          if(e.muted!==muted)e.muted=muted;" +
            "          if(!muted&&Math.abs(e.volume-vol)>0.01)e.volume=vol;" +
            "          else if(muted&&e.volume!==0)e.volume=0;" +
            "        }catch(ex){}" +
            "      }" +
            "    };" +
            "    visit(document);" +
            "  };" +
            "  setInterval(window.__pdApplyVol,250);" +
            "}" +
            "window.__pdApplyVol();" +
            "})(%.4f);";

    private static final Map<BlockPos, ManagedBrowser> BROWSERS = new ConcurrentHashMap<>();

    private static final class ManagedBrowser {
        final MCEFBrowser browser;
        String syncedServerUrl;
        String lastReportedBrowserUrl;
        int resW;
        int resH;
        int lastNavRev;
        long lastInRangeMs;
        long lastPoweredMs;
        long lastLocalInteractionMs;
        long lastUrlPollMs;
        long lastAudioSyncMs;
        double lastAppliedVolume;

        ManagedBrowser(MCEFBrowser browser, String url, int resW, int resH, int lastNavRev) {
            long now = System.currentTimeMillis();
            this.browser = browser;
            this.syncedServerUrl = url;
            this.lastReportedBrowserUrl = url;
            this.resW = resW;
            this.resH = resH;
            this.lastNavRev = lastNavRev;
            this.lastInRangeMs = now;
            this.lastPoweredMs = now;
            this.lastLocalInteractionMs = 0L;
            this.lastUrlPollMs = now;
            this.lastAudioSyncMs = 0L;
            this.lastAppliedVolume = -1.0;
        }
    }

    public static boolean isMcefReady() {
        try {
            return MCEF.isInitialized();
        } catch (Throwable t) {
            return false;
        }
    }

    public static double getEffectiveActiveRadius() {
        double clientMax = PowerDisplayConfig.CLIENT_SPEC.isLoaded()
                ? PowerDisplayConfig.CLIENT.maxRenderDistance.get() : 16.0;
        double serverMax = PowerDisplayConfig.SERVER_SPEC.isLoaded()
                ? PowerDisplayConfig.SERVER.autoSleepRadius.get() : 16.0;
        return Math.min(clientMax, serverMax);
    }

    private static int getMaxActiveBrowsers() {
        return PowerDisplayConfig.CLIENT_SPEC.isLoaded()
                ? PowerDisplayConfig.CLIENT.maxActiveBrowsers.get() : 4;
    }

    public static void markLocalInteraction(BlockPos controllerPos) {
        ManagedBrowser mb = BROWSERS.get(controllerPos);
        if (mb != null) {
            mb.lastLocalInteractionMs = System.currentTimeMillis();
        }
    }

    @Nullable
    public static MCEFBrowser getOrCreate(DisplayBlockEntity controller) {
        if (!controller.isController() || !controller.isScreenPowered() || controller.isVirtual()) {
            return null;
        }
        if (!isMcefReady()) {
            return null;
        }

        Minecraft mc = Minecraft.getInstance();
        Player player = mc.player;
        double maxDist = getEffectiveActiveRadius();
        double distSq = 0.0;
        if (player != null) {
            distSq = SableCompat.distanceSquared(controller.getLevel(), controller.getScreenCenterBlockPos(), player);
            if (distSq > maxDist * maxDist) {
                return null;
            }
        }

        BlockPos key = controller.getBlockPos().immutable();
        int maxW = PowerDisplayConfig.CLIENT_SPEC.isLoaded() ? PowerDisplayConfig.CLIENT.maxBrowserWidth.get() : 1920;
        int maxH = PowerDisplayConfig.CLIENT_SPEC.isLoaded() ? PowerDisplayConfig.CLIENT.maxBrowserHeight.get() : 1080;
        int targetW = Math.min(controller.getResWidth(), maxW);
        int targetH = Math.min(controller.getResHeight(), maxH);
        String serverUrl = controller.getUrl();

        ManagedBrowser managed = BROWSERS.get(key);
        if (managed == null) {
            // Anti-spam browser cap: if already at limit, evict farthest browser if this one is closer
            int maxBrowsers = getMaxActiveBrowsers();
            if (BROWSERS.size() >= maxBrowsers) {
                BlockPos farthest = findFarthestEvictableBrowser(controller.getLevel(), player, distSq);
                if (farthest == null) {
                    return null;
                }
                destroyBrowser(farthest);
            }

            try {
                MCEFBrowser browser = MCEF.createBrowser(serverUrl, false, targetW, targetH);
                browser.setCursorChangeListener(cursorId -> {});
                managed = new ManagedBrowser(browser, serverUrl, targetW, targetH, controller.getNavRevision());
                BROWSERS.put(key, managed);
                // Immediately push current attenuated volume once page starts loading
                applyVolumeToBrowser(managed, computeEffectiveVolume(controller, distSq, maxDist, mc), true);
            } catch (Throwable t) {
                PowerDisplayMod.LOGGER.error("Failed to create MCEF browser for display at {}", key, t);
                return null;
            }
        } else {
            long now = System.currentTimeMillis();
            managed.lastInRangeMs = now;
            managed.lastPoweredMs = now;

            if (managed.resW != targetW || managed.resH != targetH) {
                managed.resW = targetW;
                managed.resH = targetH;
                managed.browser.resize(targetW, targetH);
            }

            if (controller.getNavRevision() != managed.lastNavRev) {
                managed.lastNavRev = controller.getNavRevision();
                String action = controller.getPendingNavAction();
                switch (action) {
                    case "back" -> {
                        if (managed.browser.canGoBack()) managed.browser.goBack();
                    }
                    case "forward" -> {
                        if (managed.browser.canGoForward()) managed.browser.goForward();
                    }
                    case "reload" -> managed.browser.reload();
                    case "home" -> {
                        managed.syncedServerUrl = serverUrl;
                        managed.lastReportedBrowserUrl = serverUrl;
                        managed.browser.loadURL(serverUrl);
                    }
                    default -> {
                        if (!serverUrl.equals(managed.syncedServerUrl)) {
                            managed.syncedServerUrl = serverUrl;
                            managed.lastReportedBrowserUrl = serverUrl;
                            managed.browser.loadURL(serverUrl);
                        }
                    }
                }
            } else if (!serverUrl.equals(managed.syncedServerUrl)) {
                managed.syncedServerUrl = serverUrl;
                UUID localPlayerId = player != null ? player.getUUID() : null;
                boolean isOwnSync = localPlayerId != null && localPlayerId.equals(controller.getLastUrlAuthor());
                String currentActual = safeGetUrl(managed.browser);
                if (!isOwnSync && !serverUrl.equals(currentActual)) {
                    managed.lastReportedBrowserUrl = serverUrl;
                    managed.browser.loadURL(serverUrl);
                } else {
                    managed.lastReportedBrowserUrl = serverUrl;
                }
            }
        }

        return managed.browser;
    }

    @Nullable
    private static BlockPos findFarthestEvictableBrowser(@Nullable Level level, @Nullable Player player, double candidateDistSq) {
        BlockPos farthestPos = null;
        double farthestDistSq = candidateDistSq;
        for (BlockPos pos : BROWSERS.keySet()) {
            // Never evict a display the player is actively controlling right now
            if (ControlModeManager.isInControlModeFor(pos)) continue;
            double dSq = (level != null && player != null)
                    ? SableCompat.distanceSquared(level, pos, player)
                    : Double.MAX_VALUE;
            if (dSq > farthestDistSq) {
                farthestDistSq = dSq;
                farthestPos = pos;
            }
        }
        return farthestPos;
    }

    private static double computeEffectiveVolume(DisplayBlockEntity ctrl, double distSq, double maxDist, Minecraft mc) {
        double baseVol = Mth.clamp(ctrl.getVolume(), 0.0, 1.0);
        if (baseVol <= 0.001) return 0.0;

        double masterVol = mc.options != null ? mc.options.getSoundSourceVolume(SoundSource.MASTER) : 1.0;
        if (masterVol <= 0.001) return 0.0;

        double dist = Math.sqrt(Math.max(0.0, distSq));
        if (dist >= maxDist) return 0.0;

        double falloffRange = Math.max(1.0, maxDist - FULL_AUDIO_DISTANCE);
        double norm = Mth.clamp(1.0 - (dist - FULL_AUDIO_DISTANCE) / falloffRange, 0.0, 1.0);
        // Quadratic distance attenuation feels natural in 3D Minecraft space
        double distanceFactor = norm * norm;

        return Mth.clamp(baseVol * masterVol * distanceFactor, 0.0, 1.0);
    }

    private static void applyVolumeToBrowser(ManagedBrowser mb, double volume, boolean force) {
        long now = System.currentTimeMillis();
        boolean changed = Math.abs(volume - mb.lastAppliedVolume) > 0.015;
        boolean periodicRefresh = (now - mb.lastAudioSyncMs) >= 1_200L;

        if (!force && !changed && !periodicRefresh) {
            return;
        }
        if (!force && (now - mb.lastAudioSyncMs) < AUDIO_SYNC_INTERVAL_MS && volume > 0.002) {
            return;
        }

        mb.lastAppliedVolume = volume;
        mb.lastAudioSyncMs = now;

        String js = String.format(Locale.ROOT, AUDIO_HOOK_JS_TEMPLATE, volume);
        try {
            mb.browser.executeJavaScript(js, "", 0);
            Vector<Long> frameIds = mb.browser.getFrameIdentifiers();
            if (frameIds != null && frameIds.size() > 1) {
                for (Long fid : frameIds) {
                    CefFrame frame = mb.browser.getFrame(fid);
                    if (frame != null && !frame.isMain()) {
                        frame.executeJavaScript(js, "", 0);
                    }
                }
            }
        } catch (Throwable ignored) {
        }
    }

    @Nullable
    public static MCEFBrowser getExisting(BlockPos controllerPos) {
        ManagedBrowser managed = BROWSERS.get(controllerPos);
        return managed != null ? managed.browser : null;
    }

    public static void destroyBrowser(BlockPos pos) {
        ManagedBrowser removed = BROWSERS.remove(pos);
        if (removed != null) {
            closeSafely(removed);
        }
    }

    public static void destroyAll() {
        for (ManagedBrowser mb : BROWSERS.values()) {
            closeSafely(mb);
        }
        BROWSERS.clear();
    }

    private static void closeSafely(ManagedBrowser mb) {
        try {
            // Mute immediately before closing so audio stops on the exact frame
            mb.browser.executeJavaScript(String.format(Locale.ROOT, AUDIO_HOOK_JS_TEMPLATE, 0.0), "", 0);
        } catch (Throwable ignored) {}
        try {
            mb.browser.close();
        } catch (Throwable ignored) {}
    }

    /**
     * Runs every client tick:
     * 1. Updates 3D distance-attenuated volume on every active browser.
     * 2. Immediately mutes & swiftly closes any browser beyond 1 chunk (16 blocks) or powered off/standby.
     * 3. Syncs navigated URLs back to the server for multiplayer persistence.
     */
    public static void tickMaintenance() {
        Minecraft mc = Minecraft.getInstance();
        Level level = mc.level;
        Player player = mc.player;
        if (level == null || player == null) {
            if (!BROWSERS.isEmpty()) destroyAll();
            return;
        }

        long now = System.currentTimeMillis();
        double maxDist = getEffectiveActiveRadius();
        double maxDistSq = maxDist * maxDist;

        Iterator<Map.Entry<BlockPos, ManagedBrowser>> it = BROWSERS.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<BlockPos, ManagedBrowser> entry = it.next();
            BlockPos pos = entry.getKey();
            ManagedBrowser mb = entry.getValue();

            if (!level.isLoaded(pos)
                    || !(level.getBlockEntity(pos) instanceof DisplayBlockEntity dbe)
                    || !dbe.isController()) {
                it.remove();
                closeSafely(mb);
                continue;
            }

            // Check powered / standby state
            if (!dbe.isScreenPowered()) {
                applyVolumeToBrowser(mb, 0.0, mb.lastAppliedVolume > 0.002);
                if (now - mb.lastPoweredMs > UNPOWERED_CLOSE_GRACE_MS) {
                    it.remove();
                    closeSafely(mb);
                }
                continue;
            }
            mb.lastPoweredMs = now;

            // Check 1-chunk (16-block) proximity & update 3D spatial volume
            double distSq = SableCompat.distanceSquared(level, dbe.getScreenCenterBlockPos(), player);
            if (distSq > maxDistSq) {
                // Immediately silence when leaving 1-chunk radius, then shut down Chromium cleanly
                applyVolumeToBrowser(mb, 0.0, mb.lastAppliedVolume > 0.002);
                if (now - mb.lastInRangeMs > OUT_OF_RANGE_GRACE_MS) {
                    it.remove();
                    closeSafely(mb);
                }
                continue;
            }
            mb.lastInRangeMs = now;

            double effectiveVol = computeEffectiveVolume(dbe, distSq, maxDist, mc);
            applyVolumeToBrowser(mb, effectiveVol, false);

            // Sync navigated URL to server if local player recently interacted
            if (now - mb.lastLocalInteractionMs < 15_000L && now - mb.lastUrlPollMs >= URL_POLL_INTERVAL_MS) {
                mb.lastUrlPollMs = now;
                String currentUrl = safeGetUrl(mb.browser);
                if (currentUrl != null
                        && (currentUrl.startsWith("http://") || currentUrl.startsWith("https://"))
                        && !currentUrl.equals(mb.lastReportedBrowserUrl)) {
                    mb.lastReportedBrowserUrl = currentUrl;
                    mb.syncedServerUrl = currentUrl;
                    PacketDistributor.sendToServer(new DisplayUrlSyncPayload(pos, currentUrl));
                }
            }
        }
    }

    @Nullable
    private static String safeGetUrl(MCEFBrowser browser) {
        try {
            return browser.getURL();
        } catch (Throwable t) {
            return null;
        }
    }

    private BrowserManager() {}
}
