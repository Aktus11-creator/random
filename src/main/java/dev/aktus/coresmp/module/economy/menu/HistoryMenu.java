package dev.aktus.coresmp.module.economy.menu;

import dev.aktus.coresmp.core.menu.Button;
import dev.aktus.coresmp.core.menu.Items;
import dev.aktus.coresmp.core.menu.PagedMenu;
import dev.aktus.coresmp.core.message.Messages;
import dev.aktus.coresmp.module.economy.EconomyModule;
import dev.aktus.coresmp.module.economy.EconomyRepository;
import dev.aktus.coresmp.module.economy.TxType;
import org.bukkit.Material;
import org.bukkit.entity.Player;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.UUID;

/** The player's most recent money movements, newest first. */
public final class HistoryMenu extends PagedMenu<EconomyRepository.TxRecord> {

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
        .withZone(ZoneId.systemDefault());

    private final EconomyModule economy;

    public HistoryMenu(final EconomyModule economy, final Player viewer, final List<EconomyRepository.TxRecord> records) {
        super(economy.plugin().menus(), viewer, 6, economy.messages().get("economy.history.title"), records);
        this.economy = economy;
    }

    @Override
    protected Button entry(final EconomyRepository.TxRecord tx, final int index) {
        final Messages msg = economy.messages();
        final UUID me = viewer.getUniqueId();
        final boolean incoming = me.equals(tx.to()) && !me.equals(tx.from());
        final String server = msg.string("economy.history.server");
        final boolean set = tx.type() == TxType.ADMIN_SET;
        final String nameKey = set ? "economy.history.set-name"
            : incoming ? "economy.history.incoming-name" : "economy.history.outgoing-name";
        final Items item = Items.of(set ? Material.YELLOW_DYE : incoming ? Material.LIME_DYE : Material.RED_DYE)
            .name(msg.get(nameKey,
                Messages.raw("amount", economy.format(tx.amount())),
                Messages.raw("type", economy.typeName(tx.type()))))
            .lore(msg.list("economy.history.entry-lore",
                Messages.raw("from", name(tx.from(), tx.fromName(), server)),
                Messages.raw("to", name(tx.to(), tx.toName(), server)),
                Messages.raw("date", DATE.format(Instant.ofEpochMilli(tx.createdAt())))));
        if (tx.note() != null && !tx.note().isBlank()) {
            item.lore(msg.get("economy.history.note-lore", Messages.raw("note", tx.note())));
        }
        return Button.display(item.build());
    }

    private static String name(final UUID uuid, final String name, final String server) {
        if (uuid == null) {
            return server;
        }
        return name != null ? name : uuid.toString().substring(0, 8);
    }
}
