package com.bw.ardenner.ui;

import java.util.List;

/**
 * The {@link ColorTabs} of a PDF window: a click opens the panel of the tab in the {@link TabDrawer} beside the strip
 * and closes the one that was open, a click on the open tab hides its panel. At most one tab is open; with a
 * document the one that was open last ({@link #restore}).
 */
final class SideTabs extends ColorTabs {

    SideTabs(List<Spec> specs) {
        super(specs);
    }

    /**
     * @return The identifier of the open tab, null if its panel is hidden.
     */
    String openTab() {
        return open.isEmpty() ? null : open.iterator().next();
    }

    /**
     * Opens the tab that was open last, or none if the panel was hidden. An unknown tab (e.g. of another version) changes
     * nothing. No listener is called.
     *
     * @param id The tab, empty for a hidden panel.
     */
    void restore(String id) {
        if (id.isEmpty()) {
            open.clear();
            syncButtons();
        } else {
            select(id);
        }
    }

    @Override
    void change(String id) {
        boolean wasOpen = open.contains(id);
        open.clear();
        if (!wasOpen)
            open.add(id);
    }
}
