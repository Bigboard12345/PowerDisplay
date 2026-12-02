# Create: Power Display (1.21.1 NeoForge)

**Create: Power Display** is a multiblock web display mod for Minecraft `1.21.1` (NeoForge).  
It is designed from the ground up to integrate **Create**'s Ponder system, **Create: Power Grid**'s realistic electrical simulation, and **MCEF (Chromium)** browser rendering.

## Key Features

- **Realistic Power Integration via Create: Power Grid `Device Connector`**
  - Built with a clean, all-in-one monitor housing with no protruding electrodes—attach Power Grid's **Device Connector** to the back, side, top, or bottom of any display tile to supply power.
  - Operates within a realistic mains voltage range (**100V – 250V**, rated **220V**), with power draw scaling proportionally to multiblock screen size.
  - Drops into an unpowered state below 100V, and overheats (`ThermalBehaviour`) and breaks if voltage exceeds 250V.
  - Supports **Create Engineers' Goggles** to inspect real-time voltage (V), current (A), wattage (W), screen size/resolution, standby status, and active users.
- **3D Spatial Audio & 1-Chunk Auto-Sleep (Anti-Spam)**
  - Monitor audio plays at full volume within 3 blocks, fades smoothly with distance, and mutes completely beyond 16 blocks (1 chunk), while also respecting Minecraft's Master Volume.
  - Automatically enters **Standby** mode when no player is within 1 chunk (16 blocks), turning off the display, muting audio, and closing the Chromium tab to save server/client resources.
  - Enforces a configurable client-side cap on simultaneous active Chromium tabs (default: 4 closest displays) to prevent lag from display spamming.
- **Multiplayer Real-Time Sync & Multi-Peripheral Support**
  - Mouse clicks, scrolling, cursor movement, keyboard typing, volume changes, and page navigation (URL) are synchronized in real time via the server to all players viewing the same monitor.
  - Safely supports multiple keyboards and mice linked to a single display (independent keyboard and mouse channels allow 2-player co-op, with clean handoff and automatic release if another player takes over the same channel).
- **Multiblock Web Display Expansion**
  - Place multiple Display blocks side by side to automatically merge them into a unified widescreen display (up to `16×10`).
- **Shift + Right-Click Configuration (Resolution, URL & Volume)**
  - **Shift + Right-Click** any Display block to configure pixel resolution (presets `640×360`, `854×480`, `1280×720`, `1920×1080`, Fit Aspect, or custom input), URL, Back/Forward/Reload navigation, monitor audio volume (`0%–100%` + Mute), and live mouse cursor sensitivity.
- **No Touchscreen — Peripheral & Bare-Hand Mouse Control**
  - Direct clicking on the monitor screen itself is disabled; mouse control only works through a linked **Mouse** or **Keyboard & Mouse** block.
  - **Bare-Hand Rule**: While in Mouse Control Mode, cursor movement, clicks, and scrolling are only recognized when your **main hand is empty**. Holding any item pauses mouse input so building, wiring, and wrenching are never interrupted.
- **Keyboard, Mouse & Single-Block Combination**
  - Place **Keyboard** and **Mouse** blocks individually, or **Right-Click a placed Keyboard while holding a Mouse** (or vice versa) to combine both into a **single block**.
  - Automatically links to the nearest Display within 16 blocks, or **Shift + Right-Click** a Display while holding a Keyboard/Mouse to bind it manually.
- **Free-Camera (Unlocked) & High-Sensitivity Mouse Control**
  - Right-click a placed Keyboard, Mouse, or Keyboard & Mouse block to enter Control Mode without locking your camera.
  - Instead of strict 1:1 crosshair aiming, the virtual cursor uses **amplified camera rotation delta** (default `2.5x`, adjustable `0.5x–10.0x` live in the settings screen) for smooth per-frame movement across large screens with minimal head movement.
  - Look back and click the peripheral block again (or press `ESC`) to release control anytime.
- **Create Ponder Tutorials**
  - Hold `W` while hovering over the Display, Keyboard, or Mouse item to view animated Create Ponder guides.
- **Sable / Create: Aeronautics Compatibility (`sable-companion`)**
  - Multiblock screens, URL/resolution settings, peripheral bindings, distance/audio checks, raycasting, and multiplayer sync continue working seamlessly on moving and rotating airships/SubLevels.

## Required Dependencies (Minecraft 1.21.1 / NeoForge)

- **NeoForge** `21.1+`
- **Create** `6.0.9+` (includes Ponder)
- **Create: Power Grid** `0.6.0+` (+ Architectury API)
- **MCEF (Minecraft Chromium Embedded Framework)** `2.1.0+` *(Client only)*

## How to Build

```bash
./gradlew build
```

The compiled mod JAR will be generated in `build/libs/`.
