package com.powerdisplay;

import net.neoforged.neoforge.common.ModConfigSpec;

public final class PowerDisplayConfig {
    public static final ModConfigSpec SERVER_SPEC;
    public static final Server SERVER;

    public static final ModConfigSpec CLIENT_SPEC;
    public static final Client CLIENT;

    static {
        ModConfigSpec.Builder serverBuilder = new ModConfigSpec.Builder();
        SERVER = new Server(serverBuilder);
        SERVER_SPEC = serverBuilder.build();

        ModConfigSpec.Builder clientBuilder = new ModConfigSpec.Builder();
        CLIENT = new Client(clientBuilder);
        CLIENT_SPEC = clientBuilder.build();
    }

    public static final class Server {
        public final ModConfigSpec.DoubleValue minVoltage;
        public final ModConfigSpec.DoubleValue ratedVoltage;
        public final ModConfigSpec.DoubleValue maxVoltage;
        public final ModConfigSpec.DoubleValue resistancePerTile;
        public final ModConfigSpec.IntValue maxScreenWidth;
        public final ModConfigSpec.IntValue maxScreenHeight;
        public final ModConfigSpec.IntValue autoSleepRadius;
        public final ModConfigSpec.ConfigValue<String> defaultUrl;

        Server(ModConfigSpec.Builder builder) {
            builder.push("electrical");
            minVoltage = builder
                    .comment("Minimum realistic mains voltage (V) required to power a Display.")
                    .defineInRange("minVoltage", 100.0, 5.0, 1000.0);
            ratedVoltage = builder
                    .comment("Nominal rated operating voltage (V) displayed in tooltips and Ponder.")
                    .defineInRange("ratedVoltage", 220.0, 12.0, 1000.0);
            maxVoltage = builder
                    .comment("Maximum safe voltage (V) before overvoltage thermal damage occurs.")
                    .defineInRange("maxVoltage", 250.0, 24.0, 2000.0);
            resistancePerTile = builder
                    .comment("Electrical resistance (Ohms) per display tile. Larger screens scale down resistance in parallel (drawing more power).")
                    .defineInRange("resistancePerTile", 600.0, 10.0, 100000.0);
            builder.pop();

            builder.push("display");
            maxScreenWidth = builder
                    .comment("Maximum multiblock display width in blocks.")
                    .defineInRange("maxScreenWidth", 16, 1, 32);
            maxScreenHeight = builder
                    .comment("Maximum multiblock display height in blocks.")
                    .defineInRange("maxScreenHeight", 10, 1, 20);
            autoSleepRadius = builder
                    .comment("Radius in blocks (default 16 = 1 chunk) within which at least one player must be present or the Display automatically enters standby sleep.")
                    .defineInRange("autoSleepRadius", 16, 4, 64);
            defaultUrl = builder
                    .comment("Default homepage URL for newly placed displays.")
                    .define("defaultUrl", "https://www.google.com");
            builder.pop();
        }
    }

    public static final class Client {
        public final ModConfigSpec.IntValue maxRenderDistance;
        public final ModConfigSpec.IntValue maxActiveBrowsers;
        public final ModConfigSpec.IntValue maxBrowserWidth;
        public final ModConfigSpec.IntValue maxBrowserHeight;
        public final ModConfigSpec.DoubleValue mouseSensitivity;

        Client(ModConfigSpec.Builder builder) {
            builder.push("rendering");
            maxRenderDistance = builder
                    .comment("Maximum distance in blocks (default 16 = 1 chunk) at which MCEF web browsers stay active and audible.")
                    .defineInRange("maxRenderDistance", 16, 4, 64);
            maxActiveBrowsers = builder
                    .comment("Maximum simultaneous Chromium browser instances allowed per client (anti-spam protection; keeps the closest displays active).")
                    .defineInRange("maxActiveBrowsers", 4, 1, 16);
            maxBrowserWidth = builder
                    .comment("Maximum allowed horizontal resolution in pixels.")
                    .defineInRange("maxBrowserWidth", 1920, 320, 3840);
            maxBrowserHeight = builder
                    .comment("Maximum allowed vertical resolution in pixels.")
                    .defineInRange("maxBrowserHeight", 1080, 240, 2160);
            builder.pop();

            builder.push("controls");
            mouseSensitivity = builder
                    .comment("Virtual mouse cursor sensitivity relative to camera movement in Free-Camera Control Mode (higher = cursor moves faster than camera rotation).")
                    .defineInRange("mouseSensitivity", 2.5, 0.5, 10.0);
            builder.pop();
        }
    }

    private PowerDisplayConfig() {}
}
