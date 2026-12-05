package groupchat.model;

import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;

/**
 * Message - protocol constants and helpers.
 *
 * Every message between server and client is a single line of text with a
 * prefix that says what type it is. All the prefixes and builder methods live
 * here so there are no magic strings scattered around the code.
 *
 * Protocol summary:
 *   Client to Server: JOIN, MSG, PM, DIRECTORY, QUIT, PING
 *   Server to Client: COORDINATOR, MSG, PM, DIRECTORY, MEMBER_JOINED,
 *                     MEMBER_LEFT, NEW_COORDINATOR, PING_ACK, ERROR, SERVER_MSG
 */
public final class Message {

    public static final String JOIN            = "JOIN:";
    public static final String MSG             = "MSG:";
    public static final String PM              = "PM:";
    public static final String DIRECTORY       = "DIRECTORY:";
    public static final String QUIT            = "QUIT:";
    public static final String PING            = "PING:";
    public static final String COORDINATOR_YOU = "COORDINATOR:YOU";
    public static final String COORDINATOR     = "COORDINATOR:";
    public static final String MEMBER_JOINED   = "MEMBER_JOINED:";
    public static final String MEMBER_LEFT     = "MEMBER_LEFT:";
    public static final String NEW_COORDINATOR = "NEW_COORDINATOR:";
    public static final String PING_ACK        = "PING_ACK:";
    public static final String ERROR           = "ERROR:";
    public static final String SERVER_MSG      = "SERVER_MSG:";

    // Europe/London so timestamps are always UK time (handles GMT/BST)
    private static final ZoneId UK_ZONE = ZoneId.of("Europe/London");

    private static final DateTimeFormatter TIMESTAMP_FMT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    /** Gets the current time in UK timezone as a formatted string. */
    public static String timestamp() {
        return ZonedDateTime.now(UK_ZONE).format(TIMESTAMP_FMT);
    }

    /** Builds a broadcast message string: MSG:sender:timestamp:text */
    public static String buildBroadcast(String sender, String text) {
        return MSG + sender + ":" + timestamp() + ":" + text;
    }

    /** Builds a private message string: PM:sender:timestamp:text */
    public static String buildPrivateMessage(String sender, String text) {
        return PM + sender + ":" + timestamp() + ":" + text;
    }

    /** Builds a directory response with the given payload. */
    public static String buildDirectoryResponse(String payload) {
        return DIRECTORY + payload;
    }

    /** Builds a server announcement with a timestamp. */
    public static String buildServerMessage(String text) {
        return SERVER_MSG + timestamp() + ":" + text;
    }

    // static helpers only
    private Message() { }
}
