package dev.multimcsync;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientSendMessageEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import org.lwjgl.glfw.GLFW;

import java.util.concurrent.atomic.AtomicBoolean;

public final class MultiMCSyncClient implements ClientModInitializer {
    private static final int PORT = 39121;
    private static final AtomicBoolean HOST_MODE = new AtomicBoolean(false);
    private static KeyBinding toggleKey;
    private static SyncNetwork network;
    private static long nextConnectAttempt;

    @Override
    public void onInitializeClient() {
        toggleKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.multimcsync.toggle",
                InputUtil.Type.KEYSYM,
                GLFW.GLFW_KEY_F6,
                KeyBinding.Category.MISC
        ));
        network = new SyncNetwork(PORT);
        ClientSendMessageEvents.CHAT.register(message -> {
            if (HOST_MODE.get()) network.broadcastChat(message, false);
        });
        ClientSendMessageEvents.COMMAND.register(command -> {
            if (HOST_MODE.get()) network.broadcastChat(command, true);
        });
        ClientTickEvents.END_CLIENT_TICK.register(MultiMCSyncClient::tick);
    }

    private static void tick(MinecraftClient client) {
        while (toggleKey.wasPressed()) {
            if (!HOST_MODE.get()) {
                HOST_MODE.set(true);
                network.startHost();
                System.out.println("[MultiMCSync] Host started on localhost:" + PORT);
            } else {
                HOST_MODE.set(false);
                network.stopHost();
                System.out.println("[MultiMCSync] Host stopped");
            }
        }
        if (HOST_MODE.get()) {
            if (client.player != null && client.world != null) network.publish(State.capture(client));
            return;
        }
        if (!network.isConnected() && System.currentTimeMillis() >= nextConnectAttempt) {
            nextConnectAttempt = System.currentTimeMillis() + 2000L;
            network.tryConnect();
        }
        State received = network.pollState();
        if (received != null && client.player != null && client.world != null) received.apply(client);
    }
}
