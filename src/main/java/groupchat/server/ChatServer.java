package groupchat.server;

import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

import groupchat.coordinator.CoordinatorManager;
import groupchat.model.Message;

/**
 * ChatServer - the main server that handles everything.
 *
 * Uses the Singleton pattern so there's only one server instance. Every
 * ClientHandler needs the same member list to route messages, so multiple
 * instances would get out of sync.
 *
 * The server accepts connections, tracks who's online, routes broadcast and
 * private messages, and handles coordinator election when someone leaves.
 *
 * Each client gets its own thread (ClientHandler). Shared state is kept in a
 * ConcurrentHashMap plus a lock around the join order and coordinator ID.
 */
public class ChatServer {

    private static volatile ChatServer instance;

    /**
     * Returns the server instance, creating it on first use.
     * Double-checked locking so we don't synchronize on every call.
     */
    public static ChatServer getInstance() {
        if (instance == null) {
            synchronized (ChatServer.class) {
                if (instance == null) {
                    instance = new ChatServer();
                }
            }
        }
        return instance;
    }

    /**
     * Resets the singleton. Only used by the tests so each one gets a fresh server.
     */
    public static synchronized void resetInstance() {
        if (instance != null) {
            instance.shutdown();
        }
        instance = null;
    }

    private int port = 9999;
    private ServerSocket serverSocket;

    // thread-safe map of connected clients (clientId -> handler)
    private final Map<String, ClientHandler> clients = new ConcurrentHashMap<>();

    // keeps track of the order people joined (used for coordinator election)
    private final List<String> joinOrder = new ArrayList<>();

    // lock for synchronizing access to joinOrder and coordinatorId
    private final Object clientLock = new Object();

    private volatile String coordinatorId;
    private final CoordinatorManager coordinatorManager = new CoordinatorManager();
    private volatile boolean running = false;

    // record of joins, leaves and messages
    private final List<String> messageLog = Collections.synchronizedList(new ArrayList<>());

    // private constructor because singleton
    private ChatServer() { }

    public void setPort(int port) {
        this.port = port;
    }

    public int getPort() {
        return port;
    }

    /**
     * Starts the server and begins accepting connections.
     * Blocks on the accept loop - use startInBackground() if the caller
     * needs to carry on.
     */
    public void start() throws IOException {
        serverSocket = new ServerSocket(port);
        running = true;
        System.out.println("[Server] Listening on port " + port + "...");

        while (running) {
            try {
                Socket clientSocket = serverSocket.accept();

                System.out.println("[Server] New connection from "
                        + clientSocket.getInetAddress().getHostAddress()
                        + ":" + clientSocket.getPort());

                // spin up a new thread for this client
                ClientHandler handler = new ClientHandler(clientSocket);
                new Thread(handler, "ClientHandler-"
                        + clientSocket.getPort()).start();

            } catch (IOException e) {
                if (running) {
                    System.err.println("[Server] Accept error: "
                            + e.getMessage());
                }
                // if we're not running anymore, the socket was closed on purpose
            }
        }
    }

    /**
     * Same as start() but runs in the background so calling code can continue.
     * Mainly used in tests.
     */
    public void startInBackground() throws IOException {
        serverSocket = new ServerSocket(port);
        running = true;
        System.out.println("[Server] Listening on port " + port
                + " (background)...");

        Thread acceptThread = new Thread(() -> {
            while (running) {
                try {
                    Socket clientSocket = serverSocket.accept();
                    ClientHandler handler = new ClientHandler(clientSocket);
                    new Thread(handler, "ClientHandler-"
                            + clientSocket.getPort()).start();
                } catch (IOException e) {
                    if (running) {
                        System.err.println("[Server] Accept error: "
                                + e.getMessage());
                    }
                }
            }
        }, "ServerAcceptThread");

        acceptThread.setDaemon(true);
        acceptThread.start();
    }

    /** Shuts everything down - closes the server socket and boots all clients. */
    public void shutdown() {
        running = false;
        try {
            if (serverSocket != null && !serverSocket.isClosed()) {
                serverSocket.close();
            }
        } catch (IOException e) {
            // shutting down anyway
        }

        // let everyone know the server is going down
        for (ClientHandler handler : clients.values()) {
            handler.sendMessage(Message.buildServerMessage("Server is shutting down."));
        }
        clients.clear();
        synchronized (clientLock) {
            joinOrder.clear();
            coordinatorId = null;
        }
    }

    /**
     * Registers a new client that just connected.
     * Rejects invalid or duplicate IDs, adds them to the member list, sorts
     * out coordinator assignment and tells everyone else someone joined.
     *
     * @return false if the ID was rejected
     */
    public boolean registerClient(ClientHandler handler) {
        String id = handler.getClientId();

        if (id == null || id.isEmpty() || id.contains(":")) {
            handler.sendMessage(Message.ERROR
                    + "Invalid ID. IDs can't be empty or contain ':'.");
            return false;
        }

        // putIfAbsent so two clients joining with the same ID at once can't both get in
        if (clients.putIfAbsent(id, handler) != null) {
            handler.sendMessage(Message.ERROR
                    + "ID '" + id + "' is already taken. Please reconnect "
                    + "with a different ID.");
            return false;
        }

        boolean isFirstMember;
        synchronized (clientLock) {
            joinOrder.add(id);
            isFirstMember = (joinOrder.size() == 1);
        }

        if (isFirstMember) {
            // first person to join automatically becomes coordinator
            coordinatorId = id;
            handler.sendMessage(Message.COORDINATOR_YOU);
            handler.sendMessage(Message.buildServerMessage(
                    "Welcome, " + id
                            + "! You are the first member and have been assigned "
                            + "as the COORDINATOR of this group."));
            System.out.println("[Server] '" + id
                    + "' is the first member -> assigned as COORDINATOR.");
        } else {
            // tell them who the current coordinator is
            handler.sendMessage(Message.COORDINATOR + coordinatorId);
            handler.sendMessage(Message.buildServerMessage(
                    "Welcome, " + id
                            + "! The current coordinator is: " + coordinatorId));
            System.out.println("[Server] '" + id + "' joined. Coordinator is '"
                    + coordinatorId + "'.");
        }

        // let everyone else know about the new member
        String joinNotice = Message.MEMBER_JOINED + id;
        for (Map.Entry<String, ClientHandler> entry : clients.entrySet()) {
            if (!entry.getKey().equals(id)) {
                entry.getValue().sendMessage(joinNotice);
                entry.getValue().sendMessage(Message.buildServerMessage(
                        "Member '" + id + "' has joined the group."));
            }
        }

        messageLog.add(Message.timestamp() + " [JOIN] " + id);
        return true;
    }

    /**
     * Removes a client when they disconnect, electing a new coordinator if
     * they held the role. Safe to call more than once for the same client.
     */
    public void removeClient(String clientId) {
        ClientHandler removed = clients.remove(clientId);
        if (removed == null) {
            return; // already removed
        }

        boolean wasCoordinator;
        List<String> remainingIds;

        synchronized (clientLock) {
            joinOrder.remove(clientId);
            wasCoordinator = clientId.equals(coordinatorId);
            remainingIds = new ArrayList<>(joinOrder);
        }

        System.out.println("[Server] '" + clientId + "' disconnected."
                + (wasCoordinator ? " (was coordinator)" : ""));

        // tell everyone that this person left
        String leftNotice = Message.MEMBER_LEFT + clientId;
        for (ClientHandler handler : clients.values()) {
            handler.sendMessage(leftNotice);
            handler.sendMessage(Message.buildServerMessage(
                    "Member '" + clientId + "' has left the group."));
        }

        // if they were coordinator, we need to pick a new one
        if (wasCoordinator && !remainingIds.isEmpty()) {
            String newCoord = coordinatorManager.electNewCoordinator(remainingIds);

            if (newCoord != null) {
                coordinatorId = newCoord;
                System.out.println("[Server] New coordinator elected: '"
                        + newCoord + "'.");

                // tell the new coordinator they've been promoted
                ClientHandler newCoordHandler = clients.get(newCoord);
                if (newCoordHandler != null) {
                    newCoordHandler.sendMessage(Message.COORDINATOR_YOU);
                    newCoordHandler.sendMessage(Message.buildServerMessage(
                            "You have been elected as the new COORDINATOR!"));
                }

                // let everyone know who the new coordinator is
                String notification = Message.NEW_COORDINATOR + newCoord;
                for (Map.Entry<String, ClientHandler> entry : clients.entrySet()) {
                    entry.getValue().sendMessage(notification);
                    if (!entry.getKey().equals(newCoord)) {
                        entry.getValue().sendMessage(
                                Message.buildServerMessage(
                                        "New coordinator is: " + newCoord));
                    }
                }
            }
        } else if (wasCoordinator && remainingIds.isEmpty()) {
            coordinatorId = null;
            System.out.println(
                    "[Server] Coordinator left and no members remain.");
        }

        messageLog.add(Message.timestamp() + " [LEFT] " + clientId);
    }

    /**
     * Sends a message from one client to everyone (including the sender so
     * they can see their own message too).
     */
    public void broadcastMessage(String senderId, String text) {
        String formattedMsg = Message.buildBroadcast(senderId, text);

        messageLog.add(formattedMsg);
        System.out.println("[Server] Broadcast: " + formattedMsg);

        for (ClientHandler handler : clients.values()) {
            handler.sendMessage(formattedMsg);
        }
    }

    /**
     * Sends a private message from one client to another.
     * The sender gets a copy too so they can see it in their chat.
     */
    public void privateMessage(String senderId, String targetId,
            String text) {
        ClientHandler target = clients.get(targetId);

        if (target == null) {
            // target doesn't exist, let the sender know
            ClientHandler sender = clients.get(senderId);
            if (sender != null) {
                sender.sendMessage(Message.ERROR
                        + "User '" + targetId + "' not found.");
            }
            return;
        }

        String formattedMsg = Message.buildPrivateMessage(senderId, text);

        messageLog.add("[PRIVATE " + senderId + "->" + targetId + "] "
                + formattedMsg);
        System.out.println("[Server] PM " + senderId + " -> " + targetId
                + ": " + text);

        target.sendMessage(formattedMsg);

        // echo it back to the sender
        ClientHandler sender = clients.get(senderId);
        if (sender != null && !senderId.equals(targetId)) {
            sender.sendMessage(formattedMsg);
        }
    }

    /**
     * Sends the member directory to whoever asked for it.
     * Each entry has the format: id|ip|port|role, separated by semicolons.
     */
    public void sendDirectory(ClientHandler requester) {
        StringBuilder sb = new StringBuilder();

        synchronized (clientLock) {
            for (String id : joinOrder) {
                ClientHandler h = clients.get(id);
                if (h != null) {
                    if (sb.length() > 0) {
                        sb.append(";");
                    }
                    String role = id.equals(coordinatorId)
                            ? "COORDINATOR"
                            : "MEMBER";
                    sb.append(id).append("|")
                            .append(h.getClientIp()).append("|")
                            .append(h.getClientPort()).append("|")
                            .append(role);
                }
            }
        }

        requester.sendMessage(Message.buildDirectoryResponse(sb.toString()));
    }

    /**
     * Handles a ping from the coordinator. Just sends back an acknowledgement
     * so they know the server is still alive.
     */
    public void handlePing(String senderId) {
        if (senderId.equals(coordinatorId)) {
            ClientHandler handler = clients.get(senderId);
            if (handler != null) {
                handler.sendMessage(Message.PING_ACK
                        + Message.timestamp());
            }
            System.out.println("[Server] Heartbeat PING from coordinator '"
                    + senderId + "'.");
        }
    }

    public String getCoordinatorId() {
        return coordinatorId;
    }

    public int getClientCount() {
        return clients.size();
    }

    public List<String> getMessageLog() {
        return Collections.unmodifiableList(new ArrayList<>(messageLog));
    }

    public Set<String> getConnectedClientIds() {
        return new HashSet<>(clients.keySet());
    }

    /**
     * Entry point - starts the server on port 9999 by default,
     * or you can pass a port number as an argument.
     */
    public static void main(String[] args) {
        int port = 9999;
        if (args.length > 0) {
            try {
                port = Integer.parseInt(args[0]);
            } catch (NumberFormatException e) {
                System.err.println("Invalid port number. Using default: 9999");
            }
        }

        ChatServer server = ChatServer.getInstance();
        server.setPort(port);

        try {
            server.start();
        } catch (IOException e) {
            System.err.println("[Server] Failed to start: " + e.getMessage());
            e.printStackTrace();
        }
    }
}
