package groupchat.server;

import java.io.*;
import java.net.Socket;

import groupchat.model.Message;

/**
 * ClientHandler - runs on its own thread for each connected client.
 *
 * When someone connects to the server, one of these gets created to handle
 * all the communication with that specific client. It reads incoming messages,
 * figures out what command they sent (MSG, PM, QUIT, etc), and tells the
 * server to do the right thing.
 *
 * The thread runs until the client sends QUIT, disconnects or the connection
 * drops. In every case the client is removed from the server at the end.
 */
public class ClientHandler implements Runnable {

    private final Socket socket;
    private BufferedReader in;
    private PrintWriter out;
    private String clientId;
    private final String clientIp;
    private final int clientPort;
    private volatile boolean running = true;

    /**
     * Sets up the IO streams for the client's socket.
     * The JOIN message is read later in run().
     */
    public ClientHandler(Socket socket) throws IOException {
        this.socket = socket;
        this.clientIp = socket.getInetAddress().getHostAddress();
        this.clientPort = socket.getPort();

        this.in = new BufferedReader(
                new InputStreamReader(socket.getInputStream()));
        this.out = new PrintWriter(socket.getOutputStream(), true);
    }

    /**
     * Main loop for this client handler thread.
     * First reads the JOIN command, registers the client, then just keeps
     * reading and processing commands until the client disconnects.
     */
    @Override
    public void run() {
        try {
            // first thing we expect is a JOIN message
            String joinLine = in.readLine();

            // if they disconnected before sending anything, just close up
            if (joinLine == null || !joinLine.startsWith(Message.JOIN)) {
                socket.close();
                return;
            }

            // grab their ID from the JOIN message
            this.clientId = joinLine.substring(Message.JOIN.length()).trim();

            // register with the server (also handles coordinator assignment)
            if (!ChatServer.getInstance().registerClient(this)) {
                // rejected - clear the ID so disconnect() doesn't remove
                // the existing member who owns it
                this.clientId = null;
                return;
            }

            // now just keep reading commands until they leave
            String line;
            while (running && (line = in.readLine()) != null) {
                processCommand(line);
            }

        } catch (IOException e) {
            // connection died unexpectedly - treat it like they quit
            System.err.println("[ClientHandler] IOException for client '"
                    + clientId + "': " + e.getMessage());
        } finally {
            disconnect();
        }
    }

    /**
     * Looks at the incoming message and works out what to do with it.
     * Basically just checks the prefix and calls the right server method.
     */
    private void processCommand(String line) {
        ChatServer server = ChatServer.getInstance();

        if (line.startsWith(Message.MSG)) {
            // broadcast message - strip the prefix and send to everyone
            String text = line.substring(Message.MSG.length());
            server.broadcastMessage(clientId, text);

        } else if (line.startsWith(Message.PM)) {
            // private message - need to split out the target ID and message text
            String payload = line.substring(Message.PM.length());
            int colonIdx = payload.indexOf(':');

            if (colonIdx > 0) {
                String targetId = payload.substring(0, colonIdx);
                String text = payload.substring(colonIdx + 1);
                server.privateMessage(clientId, targetId, text);
            } else {
                sendMessage(Message.ERROR
                        + "Invalid PM format. Use /pm <ID> <message>");
            }

        } else if (line.startsWith(Message.DIRECTORY)) {
            server.sendDirectory(this);

        } else if (line.startsWith(Message.PING)) {
            server.handlePing(clientId);

        } else if (line.startsWith(Message.QUIT)) {
            running = false;
        }
        // anything else we just ignore
    }

    /**
     * Sends a message back to this client.
     * Synchronized so messages from different threads don't interleave.
     */
    public synchronized void sendMessage(String message) {
        if (out != null && !socket.isClosed()) {
            out.println(message);
        }
    }

    /**
     * Cleans up when the client is done - removes them from the server
     * and closes the socket.
     */
    private void disconnect() {
        running = false;

        if (clientId != null) {
            // this might trigger a coordinator re-election if we were the coordinator
            ChatServer.getInstance().removeClient(clientId);
        }

        try {
            socket.close();
        } catch (IOException e) {
            // socket is already broken so not much we can do
        }
    }

    public String getClientId() {
        return clientId;
    }

    public String getClientIp() {
        return clientIp;
    }

    public int getClientPort() {
        return clientPort;
    }
}
