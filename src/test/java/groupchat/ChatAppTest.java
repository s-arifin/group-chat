package groupchat;

import java.io.*;
import java.net.Socket;
import java.util.Arrays;
import java.util.List;
import java.util.ArrayList;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;

import groupchat.server.ChatServer;
import groupchat.coordinator.CoordinatorManager;
import groupchat.model.Message;

/**
 * Tests for the group chat application.
 *
 * Most of these are integration tests - they start a real server and connect
 * raw sockets to it as clients, so the actual networking and routing gets
 * tested rather than mocks.
 *
 * Tests:
 * 1. Check the first person to join becomes coordinator
 * 2. Check broadcast messages go to everyone
 * 3. Check PMs only go to the right person
 * 4. Check coordinator re-election works when the coordinator leaves
 * 5. Check the CoordinatorManager picks the right person
 * 6. Check a duplicate ID is rejected without kicking the original member
 *
 * Each test gets a fresh server on a different port so they don't interfere
 * with each other.
 */
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
public class ChatAppTest {

    private static int nextPort = 10000;
    private ChatServer server;
    private int testPort;

    @BeforeEach
    void setUp() throws Exception {
        // reset everything so each test starts clean
        ChatServer.resetInstance();

        testPort = nextPort++;
        server = ChatServer.getInstance();
        server.setPort(testPort);
        server.startInBackground();

        // give the server a moment to start
        Thread.sleep(300);
    }

    @AfterEach
    void tearDown() {
        ChatServer.resetInstance();
    }

    /**
     * Connects a fake client to the server using a raw socket.
     * Sends the JOIN command and returns a wrapper with the socket and IO streams.
     */
    private TestClient connectClient(String clientId) throws Exception {
        Socket socket = new Socket("localhost", testPort);
        BufferedReader reader = new BufferedReader(
                new InputStreamReader(socket.getInputStream()));
        PrintWriter writer = new PrintWriter(
                socket.getOutputStream(), true);

        writer.println(Message.JOIN + clientId);
        Thread.sleep(200);

        return new TestClient(socket, reader, writer, clientId);
    }

    /** Simple wrapper to hold a test client's socket and streams. */
    private static class TestClient implements AutoCloseable {
        final Socket socket;
        final BufferedReader reader;
        final PrintWriter writer;
        final String id;

        TestClient(Socket socket, BufferedReader reader,
                   PrintWriter writer, String id) {
            this.socket = socket;
            this.reader = reader;
            this.writer = writer;
            this.id = id;
        }

        /** Reads whatever lines are available right now. */
        List<String> readAvailableLines() throws Exception {
            List<String> lines = new ArrayList<>();
            Thread.sleep(300);
            while (reader.ready()) {
                String line = reader.readLine();
                if (line != null) {
                    lines.add(line);
                }
            }
            return lines;
        }

        /** Keeps reading until we find a line with the given prefix, or we time out. */
        String readUntil(String prefix, long timeoutMs) throws Exception {
            long deadline = System.currentTimeMillis() + timeoutMs;
            while (System.currentTimeMillis() < deadline) {
                if (reader.ready()) {
                    String line = reader.readLine();
                    if (line != null && line.startsWith(prefix)) {
                        return line;
                    }
                } else {
                    Thread.sleep(50);
                }
            }
            return null;
        }

        /** Collects all lines received within a time window. */
        List<String> collectLines(long durationMs) throws Exception {
            List<String> lines = new ArrayList<>();
            long deadline = System.currentTimeMillis() + durationMs;
            while (System.currentTimeMillis() < deadline) {
                if (reader.ready()) {
                    String line = reader.readLine();
                    if (line != null) {
                        lines.add(line);
                    }
                } else {
                    Thread.sleep(50);
                }
            }
            return lines;
        }

        @Override
        public void close() throws Exception {
            socket.close();
        }
    }

    @Test
    @Order(1)
    @Timeout(value = 10, unit = TimeUnit.SECONDS)
    @DisplayName("Test 1: First member becomes coordinator")
    void testFirstMemberBecomesCoordinator() throws Exception {
        try (TestClient alice = connectClient("Alice")) {

            List<String> messages = alice.readAvailableLines();

            // should have received COORDINATOR:YOU
            boolean foundCoordinatorMsg = messages.stream()
                    .anyMatch(m -> m.equals(Message.COORDINATOR_YOU));

            assertTrue(foundCoordinatorMsg,
                    "First member should receive COORDINATOR:YOU. "
                            + "Received: " + messages);

            assertEquals("Alice", server.getCoordinatorId(),
                    "Server should report Alice as the coordinator.");
        }
    }

    @Test
    @Order(2)
    @Timeout(value = 15, unit = TimeUnit.SECONDS)
    @DisplayName("Test 2: Broadcast message reaches all clients")
    void testBroadcastMessage() throws Exception {
        try (TestClient alice = connectClient("Alice");
             TestClient bob = connectClient("Bob");
             TestClient charlie = connectClient("Charlie")) {

            // clear out the join notification messages first
            alice.readAvailableLines();
            bob.readAvailableLines();
            charlie.readAvailableLines();

            // Alice sends a message
            alice.writer.println(Message.MSG + "Hello everyone!");

            Thread.sleep(500);

            List<String> aliceMessages = alice.readAvailableLines();
            List<String> bobMessages = bob.readAvailableLines();
            List<String> charlieMessages = charlie.readAvailableLines();

            // everyone should get the message
            assertTrue(
                    aliceMessages.stream().anyMatch(
                            m -> m.startsWith("MSG:Alice:") && m.contains("Hello everyone!")),
                    "Alice should receive their own broadcast. Got: " + aliceMessages);

            assertTrue(
                    bobMessages.stream().anyMatch(
                            m -> m.startsWith("MSG:Alice:") && m.contains("Hello everyone!")),
                    "Bob should receive Alice's broadcast. Got: " + bobMessages);

            assertTrue(
                    charlieMessages.stream().anyMatch(
                            m -> m.startsWith("MSG:Alice:") && m.contains("Hello everyone!")),
                    "Charlie should receive Alice's broadcast. Got: " + charlieMessages);
        }
    }

    @Test
    @Order(3)
    @Timeout(value = 15, unit = TimeUnit.SECONDS)
    @DisplayName("Test 3: Private message reaches only the target")
    void testPrivateMessage() throws Exception {
        try (TestClient alice = connectClient("Alice");
             TestClient bob = connectClient("Bob");
             TestClient charlie = connectClient("Charlie")) {

            alice.readAvailableLines();
            bob.readAvailableLines();
            charlie.readAvailableLines();

            // Bob sends a PM to Alice
            bob.writer.println(Message.PM + "Alice:Secret hello!");

            Thread.sleep(500);

            List<String> aliceMessages = alice.readAvailableLines();
            List<String> bobMessages = bob.readAvailableLines();
            List<String> charlieMessages = charlie.readAvailableLines();

            // Alice should get the PM
            assertTrue(
                    aliceMessages.stream().anyMatch(
                            m -> m.startsWith("PM:Bob:") && m.contains("Secret hello!")),
                    "Alice should receive the PM from Bob. Got: " + aliceMessages);

            // Bob should get an echo of their own PM
            assertTrue(
                    bobMessages.stream().anyMatch(
                            m -> m.startsWith("PM:Bob:") && m.contains("Secret hello!")),
                    "Bob should receive an echo of their PM. Got: " + bobMessages);

            // Charlie should NOT get the PM
            boolean charlieGotPM = charlieMessages.stream()
                    .anyMatch(m -> m.startsWith("PM:") && m.contains("Secret hello!"));
            assertFalse(charlieGotPM,
                    "Charlie should NOT receive Bob's PM to Alice. "
                            + "Got: " + charlieMessages);
        }
    }

    @Test
    @Order(4)
    @Timeout(value = 15, unit = TimeUnit.SECONDS)
    @DisplayName("Test 4: Coordinator re-election on coordinator disconnect")
    void testCoordinatorReElection() throws Exception {
        try (TestClient alice = connectClient("Alice");
             TestClient bob = connectClient("Bob")) {

            alice.readAvailableLines();
            bob.readAvailableLines();

            // Alice should be coordinator
            assertEquals("Alice", server.getCoordinatorId(),
                    "Alice should be the initial coordinator.");

            // simulate Alice crashing
            alice.socket.close();

            Thread.sleep(1000);

            // Bob should become the new coordinator
            List<String> bobMessages = bob.collectLines(1000);

            boolean bobGotCoordinator = bobMessages.stream()
                    .anyMatch(m -> m.equals(Message.COORDINATOR_YOU));

            boolean bobGotNewCoord = bobMessages.stream()
                    .anyMatch(m -> m.startsWith(Message.NEW_COORDINATOR + "Bob"));

            assertTrue(bobGotCoordinator || bobGotNewCoord,
                    "Bob should be notified that they are the new coordinator. "
                            + "Received: " + bobMessages);

            assertEquals("Bob", server.getCoordinatorId(),
                    "Server should now report Bob as the coordinator.");
        }
    }

    @Test
    @Order(5)
    @DisplayName("Test 5: CoordinatorManager elects first member in list")
    void testCoordinatorManagerElectsFirstInList() {
        CoordinatorManager manager = new CoordinatorManager();

        // first person in the list should win
        List<String> members = Arrays.asList("Bob", "Charlie", "Dave");
        assertEquals("Bob", manager.electNewCoordinator(members),
                "Should elect the first member (Bob).");

        // single member case
        assertEquals("Alice",
                manager.electNewCoordinator(Arrays.asList("Alice")),
                "Should elect the only member.");

        // empty list should return null
        assertNull(manager.electNewCoordinator(new ArrayList<>()),
                "Should return null for an empty list.");

        // null list should return null
        assertNull(manager.electNewCoordinator(null),
                "Should return null for a null list.");
    }

    @Test
    @Order(6)
    @Timeout(value = 15, unit = TimeUnit.SECONDS)
    @DisplayName("Test 6: Duplicate ID is rejected and original member stays")
    void testDuplicateIdRejected() throws Exception {
        try (TestClient alice = connectClient("Alice")) {
            alice.readAvailableLines();

            try (TestClient imposter = connectClient("Alice")) {
                String error = imposter.readUntil(Message.ERROR, 2000);
                assertNotNull(error, "Second client with the same ID should get an ERROR.");
            }

            // give the server time to clean up the rejected connection
            Thread.sleep(500);

            assertTrue(server.getConnectedClientIds().contains("Alice"),
                    "The original Alice should still be connected.");
            assertEquals("Alice", server.getCoordinatorId(),
                    "The original Alice should still be coordinator.");
        }
    }

    @Test
    @Order(7)
    @DisplayName("Test 7: Timestamps containing colons are parsed correctly")
    void testTimestampParsing() {
        assertEquals(Message.TIMESTAMP_LENGTH, Message.timestamp().length(),
                "TIMESTAMP_LENGTH should match the timestamp format.");

        // broadcast: sender, timestamp and text should come back intact,
        // even when the text itself contains colons
        String broadcast = Message.buildBroadcast("Alice", "meet at 10:30: room 2");
        String[] parts = Message.parseTimestamped(
                broadcast.substring(Message.MSG.length()));
        assertNotNull(parts, "A broadcast payload should parse.");
        assertEquals("Alice", parts[0], "Sender should be parsed.");
        assertTrue(parts[1].matches("\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}:\\d{2}"),
                "Timestamp should be the full date and time, got: " + parts[1]);
        assertEquals("meet at 10:30: room 2", parts[2], "Text should be intact.");

        // server message: the timestamp should be stripped, leaving the text
        String server = Message.buildServerMessage("Welcome, Bob!");
        String[] serverParts = Message.splitTimestamp(
                server.substring(Message.SERVER_MSG.length()));
        assertNotNull(serverParts, "A server message payload should parse.");
        assertEquals("Welcome, Bob!", serverParts[1], "Server text should be intact.");

        // anything else should be rejected rather than mangled
        assertNull(Message.parseTimestamped("no timestamp here"),
                "A payload without a timestamp should return null.");
    }
}
