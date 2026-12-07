package dev.aktus.coresmp.core.dialog;

import org.bukkit.entity.Player;

/** A validated button press in a dialog. Always delivered on the main thread. */
public record DialogClick(Player player, String action, DialogResponse response) {

    public boolean is(final String actionId) {
        return action.equals(actionId);
    }
}
