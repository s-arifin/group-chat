package groupchat.client;

import javax.swing.*;
import javax.swing.border.*;
import javax.swing.text.*;
import java.awt.*;
import java.awt.event.*;

import groupchat.model.Message;

/**
 * ChatGUI - the Swing GUI for the chat app.
 *
 * Implements ChatClient.MessageListener (Observer pattern) so it gets notified
 * whenever a new message comes from the server. Keeps the GUI code separate
 * from the networking code.
 *
 * The GUI has two screens using CardLayout:
 *   1. Login screen - enter your ID, server IP/port, and connect
 *   2. Chat screen - see messages, type and send messages, request directory, quit
 *
 * All GUI updates are done on the Swing EDT using invokeLater() since the
 * messages come in from a different thread.
 */
public class ChatGUI extends JFrame implements ChatClient.MessageListener {

    private static final String LOGIN_CARD = "LOGIN";
    private static final String CHAT_CARD = "CHAT";
    private static final String DEFAULT_IP = "localhost";
    private static final String DEFAULT_PORT = "9999";

    // login screen components
    private JTextField idField;
    private JTextField ipField;
    private JTextField portField;
    private JButton connectButton;
    private JLabel loginStatusLabel;

    // chat screen components
    private JTextPane chatArea;
    private JTextField inputField;
    private JButton sendButton;
    private JButton directoryButton;
    private JButton quitButton;
    private JLabel statusLabel;

    // layout
    private CardLayout cardLayout;
    private JPanel cardPanel;

    // networking
    private ChatClient client;

    public ChatGUI() {
        super("Group Chat Application");
        setDefaultCloseOperation(JFrame.DO_NOTHING_ON_CLOSE);
        setSize(700, 550);
        setMinimumSize(new Dimension(500, 400));
        setLocationRelativeTo(null);

        cardLayout = new CardLayout();
        cardPanel = new JPanel(cardLayout);

        cardPanel.add(createLoginPanel(), LOGIN_CARD);
        cardPanel.add(createChatPanel(), CHAT_CARD);

        add(cardPanel);
        cardLayout.show(cardPanel, LOGIN_CARD);

        // handle window close properly
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                handleQuit();
            }
        });

        setVisible(true);
    }

    /** Creates the login screen with ID, IP, port fields and connect button. */
    private JPanel createLoginPanel() {
        JPanel panel = new JPanel(new GridBagLayout());
        panel.setBorder(BorderFactory.createEmptyBorder(30, 50, 30, 50));
        panel.setBackground(new Color(245, 245, 250));

        GridBagConstraints gbc = new GridBagConstraints();
        gbc.insets = new Insets(8, 8, 8, 8);
        gbc.fill = GridBagConstraints.HORIZONTAL;

        // title
        JLabel title = new JLabel("Group Chat Login", SwingConstants.CENTER);
        title.setFont(new Font("SansSerif", Font.BOLD, 22));
        title.setForeground(new Color(50, 50, 120));
        gbc.gridx = 0;
        gbc.gridy = 0;
        gbc.gridwidth = 2;
        panel.add(title, gbc);

        gbc.gridwidth = 1;

        // client ID field
        gbc.gridx = 0;
        gbc.gridy = 1;
        panel.add(styledLabel("Client ID:"), gbc);

        idField = new JTextField(20);
        idField.setFont(new Font("SansSerif", Font.PLAIN, 14));
        gbc.gridx = 1;
        panel.add(idField, gbc);

        // server IP field
        gbc.gridx = 0;
        gbc.gridy = 2;
        panel.add(styledLabel("Server IP:"), gbc);

        ipField = new JTextField(DEFAULT_IP, 20);
        ipField.setFont(new Font("SansSerif", Font.PLAIN, 14));
        gbc.gridx = 1;
        panel.add(ipField, gbc);

        // server port field
        gbc.gridx = 0;
        gbc.gridy = 3;
        panel.add(styledLabel("Server Port:"), gbc);

        portField = new JTextField(DEFAULT_PORT, 20);
        portField.setFont(new Font("SansSerif", Font.PLAIN, 14));
        gbc.gridx = 1;
        panel.add(portField, gbc);

        // connect button
        connectButton = new JButton("Connect");
        connectButton.setFont(new Font("SansSerif", Font.BOLD, 14));
        connectButton.setBackground(new Color(70, 130, 220));
        connectButton.setForeground(Color.BLACK);
        connectButton.setFocusPainted(false);
        connectButton.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        connectButton.addActionListener(e -> handleConnect());

        gbc.gridx = 0;
        gbc.gridy = 4;
        gbc.gridwidth = 2;
        gbc.insets = new Insets(20, 8, 8, 8);
        panel.add(connectButton, gbc);

        // status label for errors/connection status
        loginStatusLabel = new JLabel(" ", SwingConstants.CENTER);
        loginStatusLabel.setFont(new Font("SansSerif", Font.ITALIC, 12));
        loginStatusLabel.setForeground(Color.RED);
        gbc.gridy = 5;
        gbc.insets = new Insets(4, 8, 8, 8);
        panel.add(loginStatusLabel, gbc);

        // let enter key trigger connect too
        idField.addActionListener(e -> handleConnect());

        return panel;
    }

    private JLabel styledLabel(String text) {
        JLabel label = new JLabel(text);
        label.setFont(new Font("SansSerif", Font.PLAIN, 14));
        return label;
    }

    /** Creates the main chat screen with message area, input field, and buttons. */
    private JPanel createChatPanel() {
        JPanel panel = new JPanel(new BorderLayout(8, 8));
        panel.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));
        panel.setBackground(new Color(240, 240, 245));

        // status bar at the top
        statusLabel = new JLabel("Status: Not connected");
        statusLabel.setFont(new Font("SansSerif", Font.BOLD, 13));
        statusLabel.setForeground(new Color(50, 50, 120));
        statusLabel.setBorder(BorderFactory.createEmptyBorder(0, 5, 5, 0));
        panel.add(statusLabel, BorderLayout.NORTH);

        // message display area
        chatArea = new JTextPane();
        chatArea.setEditable(false);
        chatArea.setFont(new Font("Monospaced", Font.PLAIN, 13));
        chatArea.setBackground(Color.WHITE);

        JScrollPane scrollPane = new JScrollPane(chatArea);
        scrollPane.setVerticalScrollBarPolicy(
                JScrollPane.VERTICAL_SCROLLBAR_ALWAYS);
        scrollPane.setBorder(BorderFactory.createLineBorder(
                new Color(200, 200, 210)));
        panel.add(scrollPane, BorderLayout.CENTER);

        // bottom section with input and buttons
        JPanel bottomPanel = new JPanel(new BorderLayout(5, 5));
        bottomPanel.setOpaque(false);

        // input field and send button
        JPanel inputRow = new JPanel(new BorderLayout(5, 0));
        inputRow.setOpaque(false);

        inputField = new JTextField();
        inputField.setFont(new Font("SansSerif", Font.PLAIN, 14));
        inputField.addActionListener(e -> handleSend());
        inputRow.add(inputField, BorderLayout.CENTER);

        sendButton = new JButton("Send");
        sendButton.setFont(new Font("SansSerif", Font.BOLD, 13));
        sendButton.setBackground(new Color(70, 130, 220));
        sendButton.setForeground(Color.BLACK);
        sendButton.setFocusPainted(false);
        sendButton.addActionListener(e -> handleSend());
        inputRow.add(sendButton, BorderLayout.EAST);

        bottomPanel.add(inputRow, BorderLayout.NORTH);

        // button row with PM hint, directory, and quit
        JPanel buttonRow = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 5));
        buttonRow.setOpaque(false);

        JLabel pmHint = new JLabel("Private msg: /pm <ID> <message>");
        pmHint.setFont(new Font("SansSerif", Font.ITALIC, 11));
        pmHint.setForeground(Color.GRAY);
        buttonRow.add(pmHint);

        buttonRow.add(Box.createHorizontalStrut(20));

        directoryButton = new JButton("Request Directory");
        directoryButton.setFont(new Font("SansSerif", Font.PLAIN, 13));
        directoryButton.setFocusPainted(false);
        directoryButton.addActionListener(e -> handleDirectoryRequest());
        buttonRow.add(directoryButton);

        quitButton = new JButton("Quit");
        quitButton.setFont(new Font("SansSerif", Font.PLAIN, 13));
        quitButton.setBackground(new Color(220, 70, 70));
        quitButton.setForeground(Color.WHITE);
        quitButton.setFocusPainted(false);
        quitButton.addActionListener(e -> handleQuit());
        buttonRow.add(quitButton);

        bottomPanel.add(buttonRow, BorderLayout.SOUTH);

        panel.add(bottomPanel, BorderLayout.SOUTH);

        return panel;
    }

    /** Handles the connect button - validates input and tries to connect. */
    private void handleConnect() {
        String id = idField.getText().trim();
        String ip = ipField.getText().trim();
        String portStr = portField.getText().trim();

        if (id.isEmpty()) {
            loginStatusLabel.setText("Please enter a Client ID.");
            return;
        }
        if (ip.isEmpty()) {
            ip = DEFAULT_IP;
        }
        int port;
        try {
            port = Integer.parseInt(portStr);
        } catch (NumberFormatException ex) {
            loginStatusLabel.setText("Invalid port number.");
            return;
        }

        loginStatusLabel.setText("Connecting...");
        loginStatusLabel.setForeground(new Color(0, 100, 0));
        connectButton.setEnabled(false);

        String finalIp = ip;
        int finalPort = port;

        // do the connection in a background thread so the GUI doesn't freeze
        new Thread(() -> {
            try {
                client = new ChatClient(id, finalIp, finalPort);
                client.addListener(this);
                client.connect();

                // switch to chat screen on success
                SwingUtilities.invokeLater(() -> {
                    statusLabel.setText("Connected as: " + id);
                    cardLayout.show(cardPanel, CHAT_CARD);
                    inputField.requestFocusInWindow();
                    setTitle("Group Chat - " + id);
                });

            } catch (Exception ex) {
                SwingUtilities.invokeLater(() -> {
                    loginStatusLabel.setText("Connection failed: "
                            + ex.getMessage());
                    loginStatusLabel.setForeground(Color.RED);
                    connectButton.setEnabled(true);
                });
            }
        }, "ConnectThread").start();
    }

    /**
     * Handles sending a message. If it starts with /pm it's a private message,
     * otherwise it's a broadcast.
     */
    private void handleSend() {
        if (client == null || !client.isConnected())
            return;

        String text = inputField.getText().trim();
        if (text.isEmpty())
            return;

        if (text.startsWith("/pm ")) {
            // private message format: /pm targetId message
            String[] parts = text.split(" ", 3);
            if (parts.length >= 3) {
                client.sendPrivateMessage(parts[1], parts[2]);
            } else {
                appendSystemMessage("Usage: /pm <ID> <message>");
            }
        } else {
            client.sendMessage(text);
        }

        inputField.setText("");
        inputField.requestFocusInWindow();
    }

    private void handleDirectoryRequest() {
        if (client != null && client.isConnected()) {
            client.requestDirectory();
        }
    }

    private void handleQuit() {
        if (client != null && client.isConnected()) {
            client.disconnect();
        }
        dispose();
        System.exit(0);
    }

    @Override
    public void onMessageReceived(String message) {
        SwingUtilities.invokeLater(() -> parseAndDisplay(message));
    }

    @Override
    public void onDisconnected() {
        SwingUtilities.invokeLater(() -> {
            appendSystemMessage("*** Disconnected from server ***");
            statusLabel.setText("Disconnected");
            sendButton.setEnabled(false);
            directoryButton.setEnabled(false);
            inputField.setEnabled(false);
        });
    }

    /**
     * Parses the incoming server message and displays it in the chat area
     * with appropriate formatting and colours.
     */
    private void parseAndDisplay(String line) {
        if (line.equals(Message.COORDINATOR_YOU)) {
            appendStyledMessage("*** YOU ARE THE COORDINATOR ***",
                    new Color(0, 120, 0), true);
            statusLabel.setText("Connected as: " + client.getClientId()
                    + "  [COORDINATOR]");

        } else if (line.startsWith(Message.COORDINATOR)
                && !line.startsWith(Message.COORDINATOR_YOU)) {
            String coordId = line.substring(Message.COORDINATOR.length());
            appendStyledMessage("Current coordinator is: " + coordId,
                    new Color(0, 100, 180), true);

        } else if (line.startsWith(Message.NEW_COORDINATOR)) {
            String newCoord = line.substring(Message.NEW_COORDINATOR.length());
            appendStyledMessage("New coordinator elected: " + newCoord,
                    new Color(180, 100, 0), true);

            if (newCoord.equals(client.getClientId())) {
                statusLabel.setText("Connected as: " + client.getClientId()
                        + "  [COORDINATOR]");
            }

        } else if (line.startsWith(Message.MSG)) {
            // broadcast format: MSG:sender:timestamp:text
            String payload = line.substring(Message.MSG.length());
            String[] parts = payload.split(":", 3);
            if (parts.length >= 3) {
                String sender = parts[0];
                String ts = parts[1];
                String text = parts[2];
                appendStyledMessage("[" + ts + "] " + sender + ": " + text,
                        Color.BLACK, false);
            } else {
                appendText(line);
            }

        } else if (line.startsWith(Message.PM)) {
            // PM format: PM:sender:timestamp:text
            String payload = line.substring(Message.PM.length());
            String[] parts = payload.split(":", 3);
            if (parts.length >= 3) {
                String sender = parts[0];
                String ts = parts[1];
                String text = parts[2];
                appendStyledMessage("[" + ts + "] (PM) " + sender + ": " + text,
                        new Color(140, 0, 140), false);
            } else {
                appendText(line);
            }

        } else if (line.startsWith(Message.DIRECTORY)) {
            String payload = line.substring(Message.DIRECTORY.length());
            displayDirectory(payload);

        } else if (line.startsWith(Message.MEMBER_JOINED)) {
            String memberId = line.substring(Message.MEMBER_JOINED.length());
            appendStyledMessage(memberId + " joined the group.",
                    new Color(0, 130, 0), true);

        } else if (line.startsWith(Message.MEMBER_LEFT)) {
            String memberId = line.substring(Message.MEMBER_LEFT.length());
            appendStyledMessage(memberId + " left the group.",
                    new Color(180, 0, 0), true);

        } else if (line.startsWith(Message.SERVER_MSG)) {
            // strip the timestamp from the server message
            String payload = line.substring(Message.SERVER_MSG.length());
            int colonIdx = payload.indexOf(':');
            if (colonIdx > 0) {
                String text = payload.substring(colonIdx + 1);
                appendSystemMessage(text);
            } else {
                appendSystemMessage(payload);
            }

        } else if (line.startsWith(Message.PING_ACK)) {
            System.out.println("[GUI] Ping acknowledged by server.");

        } else if (line.startsWith(Message.ERROR)) {
            String errorText = line.substring(Message.ERROR.length());
            appendStyledMessage("ERROR: " + errorText, Color.RED, true);

        } else {
            appendText(line);
        }
    }

    /** Prints the member directory into the chat area, one member per line. */
    private void displayDirectory(String payload) {
        appendStyledMessage(
                "======= MEMBER DIRECTORY =======",
                new Color(0, 80, 160), true);

        if (payload == null || payload.isEmpty()) {
            appendSystemMessage("  (no members)");
        } else {
            String[] entries = payload.split(";");
            for (String entry : entries) {
                String[] fields = entry.split("\\|");
                if (fields.length >= 4) {
                    String id = fields[0];
                    String ip = fields[1];
                    String port = fields[2];
                    String role = fields[3];

                    String line = "  " + id + "  |  " + ip + ":" + port
                            + "  |  " + role;

                    Color color = "COORDINATOR".equals(role)
                            ? new Color(0, 120, 0)
                            : Color.DARK_GRAY;
                    appendStyledMessage(line, color,
                            "COORDINATOR".equals(role));
                }
            }
        }

        appendStyledMessage(
                "================================",
                new Color(0, 80, 160), true);
    }

    private void appendSystemMessage(String text) {
        appendStyledMessage("[System] " + text, Color.GRAY, false);
    }

    /** Adds coloured/styled text to the chat area. */
    private void appendStyledMessage(String text, Color color, boolean bold) {
        StyledDocument doc = chatArea.getStyledDocument();
        SimpleAttributeSet attrs = new SimpleAttributeSet();
        StyleConstants.setForeground(attrs, color);
        StyleConstants.setBold(attrs, bold);
        StyleConstants.setFontFamily(attrs, "Monospaced");
        StyleConstants.setFontSize(attrs, 13);

        try {
            doc.insertString(doc.getLength(), text + "\n", attrs);
        } catch (BadLocationException e) {
            e.printStackTrace();
        }

        // auto-scroll to bottom
        chatArea.setCaretPosition(doc.getLength());
    }

    private void appendText(String text) {
        appendStyledMessage(text, Color.BLACK, false);
    }

    public static void main(String[] args) {
        try {
            UIManager.setLookAndFeel(
                    UIManager.getSystemLookAndFeelClassName());
        } catch (Exception e) {
            // fall back to the default look and feel
        }

        SwingUtilities.invokeLater(ChatGUI::new);
    }
}
