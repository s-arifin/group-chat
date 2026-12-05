package groupchat.coordinator;

import java.util.List;

/**
 * CoordinatorManager - handles picking who becomes the coordinator.
 *
 * When the current coordinator leaves or disconnects we need to pick a new one.
 * The rule we went with is that the member who has been in the chat the
 * longest (first in the list) gets promoted.
 *
 * Kept in its own class so it can be unit tested without a running server,
 * and so the election rule only lives in one place.
 */
public class CoordinatorManager {

    /**
     * Picks a new coordinator from the list of active members.
     * Just grabs whoever is first in the list (joined earliest).
     * Returns null if nobody is left.
     */
    public String electNewCoordinator(List<String> activeMemberIds) {
        if (activeMemberIds == null || activeMemberIds.isEmpty()) {
            return null;
        }

        // first person in the list = been here the longest, so they get coordinator
        return activeMemberIds.get(0);
    }
}
