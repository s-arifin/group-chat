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

    /** Length of a timestamp from timestamp(), e.g. "2026-12-05 14:03:27". */
    public static final int TIMESTAMP_LENGTH = 19;

    /**
     * Splits a "sender:timestamp:text" payload (from MSG or PM) into
     * {sender, timestamp, text}. The timestamp has colons in it, so it is read
     * by its fixed length instead of splitting on ':'. Client IDs can't
     * contain ':', so the sender is everything before the first colon.
     * Returns null if the payload isn't in that format.
     */
    public static String[] parseTimestamped(String payload) {
        int colon = payload.indexOf(':');
        if (colon <= 0) {
            return null;
        }
        String[] rest = splitTimestamp(payload.substring(colon + 1));
        if (rest == null) {
            return null;
        }
        return new String[] { payload.substring(0, colon), rest[0], rest[1] };
    }

    /**
     * Splits a "timestamp:text" payload (from SERVER_MSG) into
     * {timestamp, text}. Returns null if it doesn't start with a timestamp.
     */
    public static String[] splitTimestamp(String payload) {
        if (payload.length() <= TIMESTAMP_LENGTH
                || payload.charAt(TIMESTAMP_LENGTH) != ':') {
            return null;
        }
        return new String[] {
                payload.substring(0, TIMESTAMP_LENGTH),
                payload.substring(TIMESTAMP_LENGTH + 1) };
    }

    // static helpers only
    private Message() { }
}
