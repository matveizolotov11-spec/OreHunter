package dev.multimcsync;

import net.minecraft.client.MinecraftClient;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;

final class SyncNetwork {
    private static final int MAX_CLIENTS = 19;
    private static final byte STATE_PACKET = 1;
    private static final byte CHAT_PACKET = 2;
    private final int port;
    private final List<Peer> peers = new CopyOnWriteArrayList<>();
    private final AtomicReference<State> latestState = new AtomicReference<>();
    private volatile boolean hostRunning;
    private volatile Socket followerSocket;
    private volatile Thread followerReader;
    private ServerSocket server;

    SyncNetwork(int port) { this.port = port; }

    void startHost() {
        if (hostRunning) return;
        hostRunning = true;
        Thread t = new Thread(() -> {
            try (ServerSocket ss = new ServerSocket()) {
                ss.setReuseAddress(true);
                ss.bind(new InetSocketAddress(InetAddress.getLoopbackAddress(), port));
                server = ss;
                while (hostRunning) {
                    Socket socket = ss.accept();
                    if (peers.size() >= MAX_CLIENTS) {
                        socket.close();
                        continue;
                    }
                    socket.setTcpNoDelay(true);
                    Peer peer = new Peer(socket);
                    peers.add(peer);
                    peer.start();
                }
            } catch (IOException e) {
                if (hostRunning) System.err.println("[MultiMCSync] Host error: " + e.getMessage());
            } finally {
                hostRunning = false;
                closePeers();
            }
        }, "MultiMCSync-Host");
        t.setDaemon(true);
        t.start();
    }

    void stopHost() {
        hostRunning = false;
        try { if (server != null) server.close(); } catch (IOException ignored) {}
        closePeers();
    }

    private void closePeers() {
        for (Peer peer : peers) peer.close();
        peers.clear();
    }

    boolean isConnected() {
        Socket s = followerSocket;
        return s != null && s.isConnected() && !s.isClosed();
    }

    void tryConnect() {
        if (isConnected() || hostRunning) return;
        try {
            Socket s = new Socket();
            s.connect(new InetSocketAddress(InetAddress.getLoopbackAddress(), port), 250);
            s.setTcpNoDelay(true);
            followerSocket = s;
            followerReader = new Thread(() -> readFollower(s), "MultiMCSync-Follower");
            followerReader.setDaemon(true);
            followerReader.start();
            System.out.println("[MultiMCSync] Connected to local host");
        } catch (IOException ignored) {
            closeFollower();
        }
    }

    void publish(State state) {
        for (Peer peer : peers) peer.sendState(state);
    }

    State pollState() { return latestState.getAndSet(null); }

    void broadcastChat(String text, boolean command) {
        byte[] data = text.getBytes(StandardCharsets.UTF_8);
        for (Peer peer : peers) peer.sendChat(data, command);
    }

    private void readFollower(Socket socket) {
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(socket.getInputStream()))) {
            while (!socket.isClosed()) {
                byte type = in.readByte();
                if (type == STATE_PACKET) {
                    float yaw = in.readFloat();
                    float pitch = in.readFloat();
                    int count = in.readUnsignedByte();
                    if (count != 22) throw new IOException("Unexpected key count");
                    boolean[] keys = new boolean[count];
                    for (int i = 0; i < count; i++) keys[i] = in.readBoolean();
                    latestState.set(State.fromNetwork(keys, yaw, pitch));
                } else if (type == CHAT_PACKET) {
                    boolean command = in.readBoolean();
                    int length = in.readInt();
                    if (length < 0 || length > 32767) throw new IOException("Invalid chat packet");
                    byte[] data = in.readNBytes(length);
                    if (data.length != length) throw new EOFException();
                    String message = new String(data, StandardCharsets.UTF_8);
                    MinecraftClient.getInstance().execute(() -> {
                        var handler = MinecraftClient.getInstance().getNetworkHandler();
                        if (handler == null) return;
                        if (command) handler.sendChatCommand(message.startsWith("/") ? message.substring(1) : message);
                        else handler.sendChatMessage(message);
                    });
                } else {
                    throw new IOException("Unknown packet " + type);
                }
            }
        } catch (IOException ignored) {
        } finally {
            closeFollower();
        }
    }

    private void closeFollower() {
        try { if (followerSocket != null) followerSocket.close(); } catch (IOException ignored) {}
        followerSocket = null;
        latestState.set(null);
    }

    private final class Peer {
        private final Socket socket;
        private final DataOutputStream out;
        private final DataInputStream in;
        private volatile boolean active = true;

        Peer(Socket socket) throws IOException {
            this.socket = socket;
            out = new DataOutputStream(new BufferedOutputStream(socket.getOutputStream()));
            in = new DataInputStream(new BufferedInputStream(socket.getInputStream()));
        }

        void start() {
            Thread t = new Thread(() -> {
                try {
                    while (active && in.read() != -1) { }
                } catch (IOException ignored) {
                } finally {
                    close();
                    peers.remove(this);
                }
            }, "MultiMCSync-Peer");
            t.setDaemon(true);
            t.start();
        }

        synchronized void sendState(State state) {
            if (!active) return;
            try {
                out.writeByte(STATE_PACKET);
                out.writeFloat(state.yaw());
                out.writeFloat(state.pitch());
                boolean[] keys = state.pressed();
                out.writeByte(keys.length);
                for (boolean key : keys) out.writeBoolean(key);
                out.flush();
            } catch (IOException e) { close(); }
        }

        synchronized void sendChat(byte[] data, boolean command) {
            if (!active) return;
            try {
                out.writeByte(CHAT_PACKET);
                out.writeBoolean(command);
                out.writeInt(data.length);
                out.write(data);
                out.flush();
            } catch (IOException e) { close(); }
        }

        void close() {
            active = false;
            try { socket.close(); } catch (IOException ignored) {}
        }
    }
}
