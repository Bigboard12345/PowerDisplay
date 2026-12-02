package com.powerdisplay.mixin;

import com.powerdisplay.client.ControlModeManager;
import net.minecraft.client.KeyboardHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(KeyboardHandler.class)
public class KeyboardHandlerMixin {

    @Inject(method = "keyPress", at = @At("HEAD"), cancellable = true)
    private void powerdisplay$onKeyPress(long windowPointer, int key, int scanCode, int action, int modifiers, CallbackInfo ci) {
        if (ControlModeManager.handleKeyPress(key, scanCode, action, modifiers)) {
            ci.cancel();
        }
    }

    @Inject(method = "charTyped", at = @At("HEAD"), cancellable = true)
    private void powerdisplay$onCharTyped(long windowPointer, int codePoint, int modifiers, CallbackInfo ci) {
        if (ControlModeManager.handleCharTyped(codePoint, modifiers)) {
            ci.cancel();
        }
    }
}
