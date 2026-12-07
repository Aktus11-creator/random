package dev.aktus.coresmp.core.menu;

import net.kyori.adventure.text.Component;
import org.bukkit.entity.Player;

import java.util.List;

/**
 * A menu that lists entries over pages. All rows except the last hold entries; the last row is the navigation
 * bar: back (0), previous (3), page (4), next (5), close (8). Slots 1, 2, 6 and 7 of that row are free for
 * {@link #drawBar(int)}.
 */
public abstract class PagedMenu<T> extends Menu {

    private List<T> entries;
    private int page;

    protected PagedMenu(final MenuService menus, final Player viewer, final int rows, final Component title,
                        final List<T> entries) {
        super(menus, viewer, Math.max(2, rows), title);
        this.entries = List.copyOf(entries);
    }

    /** The button for one entry. {@code index} is the entry's position in the whole list. */
    protected abstract Button entry(T value, int index);

    /** Extra buttons in the navigation bar; {@code barStart} is the bar's first slot. */
    protected void drawBar(final int barStart) {
    }

    protected int perPage() {
        return size() - 9;
    }

    public int pages() {
        return Math.max(1, (entries.size() + perPage() - 1) / perPage());
    }

    public void setEntries(final List<T> entries) {
        this.entries = List.copyOf(entries);
        this.page = Math.min(page, pages() - 1);
        redraw();
    }

    protected List<T> entries() {
        return entries;
    }

    @Override
    protected final void draw() {
        final int start = page * perPage();
        for (int i = 0; i < perPage() && start + i < entries.size(); i++) {
            set(i, entry(entries.get(start + i), start + i));
        }
        if (entries.isEmpty()) {
            set(perPage() / 2, menus.emptyItem());
        }
        final int bar = size() - 9;
        drawBack(bar);
        if (page > 0) {
            set(bar + 3, Button.of(menus.previousItem(), click -> {
                page--;
                redraw();
            }));
        }
        set(bar + 4, menus.pageItem(page + 1, pages(), entries.size()));
        if (page < pages() - 1) {
            set(bar + 5, Button.of(menus.nextItem(), click -> {
                page++;
                redraw();
            }));
        }
        set(bar + 8, menus.closeButton());
        drawBar(bar);
        for (int slot = bar; slot < size(); slot++) {
            if (button(slot) == null) {
                set(slot, menus.filler());
            }
        }
    }
}
