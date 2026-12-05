package groupchat.client;

import java.io.*;
import java.net.Socket;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import javax.swing.Timer;

import groupchat.model.Message;

/**
 * ChatClient - handles the networking side of things for the client.
 *
 * This is basically the middleman between the GUI and the server. It opens
 * a socket connection, sends messages, and runs a background thread that
 * listens for incoming messages from the server.
 *
 * Uses the Observer pattern - the GUI registers itself as a listener and gets
 * notified whenever a message comes in, so the networking code doesn't need
 * to know anything about Swing.
 *
 * If this client gets made coordinator, it starts a heartbeat timer that
 * pings the server every 20 seconds to show the group is still active.
 */
public class ChatClient {

    /**
     * Interface for anyone who wants to get notified about incoming messages.
     * The GUI implements this to display messages as they come in.
     * Note: callbacks come from the reader thread, not the Swing thread,
     * so make sure to use SwingUtilities.invokeLater() for GUI updates.
     */
    public interface MessageListener {
        void onMessageReceived(String message);
        void onDisconnected();
    }

    private final String clientId;
    private final String serverIp;
    private final int serverPort;
    private Socket socket;
    private PrintWriter out;
    private BufferedReader in;

    // CopyOnWriteArrayList so listeners can be added/removed while we're iterating
    private final List<MessageListener> listeners = new CopyOnWriteArrayList<>();

    private Thread readerThread;
    private volatile boolean connected = false;
    private volatile boolean isCoordinator = false;

    // swing timer for the coordinator heartbeat (fires on the EDT)
    private Timer heartbeatTimer;

    public ChatClient(String clientId, String serverIp, int serverPort) {
        this.clientId = clientId;
        this.serverIp = serverIp;
        this.serverPort = serverPort;
    }

    public void addListener(MessageListener listener) {
        listeners.add(listener);
    }

    public void removeListener(MessageListener listener) {
        listeners.remove(listener);
    }

    private void notifyListeners(String message) {
        for (MessageListener listener : listeners) {
            listener.onMessageReceived(message);
        }
    }

    private void notifyDisconnected() {
        for (MessageListener listener : listeners) {
            listener.onDisconnected();
        }
    }

    /**
     * Connects to the server and sends the JOIN message.
     * Also kicks off the background thread that reads incoming messages.
     */
    public void connect() throws IOException {
        socket = new Socket(serverIp, serverPort);
        out = new PrintWriter(socket.getOutputStream(), true);
        in = new BufferedReader(
                new InputStreamReader(socket.getInputStream()));

        connected = true;

        // tell the server who we are
        out.println(Message.JOIN + clientId);

        // start listening for messages in the background
        readerThread = new Thread(this::readLoop, "ClientReader-" + clientId);
        readerThread.setDaemon(true);
        readerThread.start();
    }

    /**
     * Runs in a background thread, constantly reading messages from the server.
     * Handles coordinator-related messages specially (starting/stopping heartbeat).
     */
    private void readLoop() {
        try {
            String line;
            while (connected && (line = in.readLine()) != null) {
                // check if we just got made coordinator
                if (line.equals(Message.COORDINATOR_YOU)) {
                    isCoordinator = true;
                    startHeartbeat();
                }

                // check if someone else became coordinator
                if (line.startsWith(Message.NEW_COORDINATOR)) {
                    String newCoordId = line.substring(Message.NEW_COORDINATOR.length());
                    if (!newCoordId.equals(clientId)) {
                        // not us anymore, stop pinging
                        isCoordinator = false;
                        stopHeartbeat();
                    }
                    // if it IS us, the COORDINATOR:YOU message handles it
                }

                // let all listeners know about the message
                notifyListeners(line);
            }
        } catch (IOException e) {
            if (connected) {
                System.err.println("[Client " + clientId
                        + "] Connection lost: " + e.getMessage());
            }
        } finally {
            connected = false;
            stopHeartbeat();
            notifyDisconnected();
        }
    }

    /**
     * Starts pinging the server every 20 seconds.
     * Only the coordinator does this.
     */
    private void startHeartbeat() {
        stopHeartbeat(); // stop any existing timer first

        heartbeatTimer = new Timer(20_000, e -> {
            if (connected && isCoordinator) {
                sendRaw(Message.PING + clientId);
                System.out.println("[Client " + clientId
                        + "] Sent heartbeat PING.");
            }
        });
        heartbeatTimer.setRepeats(true);
        heartbeatTimer.start();
        System.out.println("[Client " + clientId
                + "] Heartbeat timer started (20s interval).");
    }

    private void stopHeartbeat() {
        if (heartbeatTimer != null) {
            heartbeatTimer.stop();
            heartbeatTimer = null;
        }
    }

    /** Sends a broadcast message to everyone. */
    public void sendMessage(String text) {
        sendRaw(Message.MSG + text);
    }

    /** Sends a PM to a specific person. */
    public void sendPrivateMessage(String targetId, String text) {
        sendRaw(Message.PM + targetId + ":" + text);
    }

    /** Asks the server for the member directory. */
    public void requestDirectory() {
        sendRaw(Message.DIRECTORY);
    }

    /** Sends QUIT and closes the connection. */
    public void disconnect() {
        if (!connected)
            return;

        stopHeartbeat();

        // send QUIT before flipping the flag, otherwise sendRaw drops it
        sendRaw(Message.QUIT);
        connected = false;

        try {
            if (socket != null && !socket.isClosed()) {
                socket.close();
            }
        } catch (IOException e) {
            // already disconnecting, nothing to do
        }
    }

    /**
     * Low-level send method. Synchronized so two threads can't write
     * to the socket at the same time.
     */
    private synchronized void sendRaw(String line) {
        if (out != null && connected) {
            out.println(line);
        }
    }

    public String getClientId() {
        return clientId;
    }

    public boolean isConnected() {
        return connected;
    }

    public boolean isCoordinator() {
        return isCoordinator;
    }
}
