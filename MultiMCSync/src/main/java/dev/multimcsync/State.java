package dev.multimcsync;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.option.KeyBinding;

final class State {
    private static final int KEY_COUNT = 22;
    private static final boolean[] PREVIOUS = new boolean[KEY_COUNT];
    private final boolean[] pressed;
    private final float yaw;
    private final float pitch;

    private State(boolean[] pressed, float yaw, float pitch) {
        this.pressed = pressed;
        this.yaw = yaw;
        this.pitch = pitch;
    }

    static State capture(MinecraftClient client) {
        KeyBinding[] keys = keys(client);
        boolean[] values = new boolean[KEY_COUNT];
        for (int i = 0; i < keys.length; i++) values[i] = keys[i].isPressed();
        return new State(values, client.player.getYaw(), client.player.getPitch());
    }

    void apply(MinecraftClient client) {
        KeyBinding[] keys = keys(client);
        for (int i = 0; i < keys.length; i++) {
            keys[i].setPressed(pressed[i]);
            if (i >= 9 && pressed[i] && !PREVIOUS[i]) KeyBinding.onKeyPressed(keys[i].getBoundKey());
            PREVIOUS[i] = pressed[i];
        }
        client.player.setYaw(yaw);
        client.player.setPitch(pitch);
    }

    boolean[] pressed() { return pressed; }
    float yaw() { return yaw; }
    float pitch() { return pitch; }

    static State fromNetwork(boolean[] pressed, float yaw, float pitch) {
        return new State(pressed, yaw, pitch);
    }

    private static KeyBinding[] keys(MinecraftClient c) {
        return new KeyBinding[] {
                c.options.forwardKey, c.options.backKey,
                c.options.leftKey, c.options.rightKey,
                c.options.jumpKey, c.options.sneakKey, c.options.sprintKey,
                c.options.attackKey, c.options.useKey,
                c.options.inventoryKey, c.options.dropKey,
                c.options.swapHandsKey, c.options.pickItemKey,
                c.options.hotbarKeys[0], c.options.hotbarKeys[1],
                c.options.hotbarKeys[2], c.options.hotbarKeys[3],
                c.options.hotbarKeys[4], c.options.hotbarKeys[5],
                c.options.hotbarKeys[6], c.options.hotbarKeys[7],
                c.options.hotbarKeys[8]
        };
    }
}
