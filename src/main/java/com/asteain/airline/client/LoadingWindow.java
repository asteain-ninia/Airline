package com.asteain.airline.client;

import com.asteain.airline.Airline;
import com.asteain.airline.colony.LoadingModuleView;
import com.asteain.airline.network.LoadingOrderPayload;
import com.ldtteam.blockui.Pane;
import com.ldtteam.blockui.controls.Button;
import com.ldtteam.blockui.controls.Text;
import com.ldtteam.blockui.views.ScrollingList;
import com.minecolonies.core.client.gui.AbstractModuleWindow;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.Locale;

/**
 * The loading tab of the airfield's window: the server's tick and the chunks the routes keep loaded at the top; for every
 * colony a route is drawn to, how it is loaded (the button goes round always, on visits, never), whether it is loaded and
 * runs now or why not, and its chunks and citizens. Client only.
 */
public class LoadingWindow extends AbstractModuleWindow<LoadingModuleView> {
    private static final String KEY = "com." + Airline.MOD_ID + ".gui.loading.";
    private final ScrollingList list;
    private final Text empty, summary;
    private int shown = -1;

    public LoadingWindow(LoadingModuleView view) {
        super(view, ResourceLocation.fromNamespaceAndPath(Airline.MOD_ID, "gui/layouthuts/layoutloading.xml"));
        list = window.findPaneOfTypeByID("colonies", ScrollingList.class);
        empty = window.findPaneOfTypeByID("empty", Text.class);
        summary = window.findPaneOfTypeByID("summary", Text.class);
        registerButton("mode", this::cycle);
    }

    @Override
    public void onOpened() {
        super.onOpened();
        list.setDataProvider(new ScrollingList.DataProvider() {
            @Override
            public int getElementCount() {
                return moduleView.rows.size();
            }

            @Override
            public void updateElement(int index, Pane row) {
                fill(moduleView.rows.get(index), row);
            }
        });
        refresh();
    }

    @Override
    public void onUpdate() {
        super.onUpdate();
        if (shown != moduleView.version) refresh();
    }

    private void refresh() {
        shown = moduleView.version;
        long loaded = moduleView.rows.stream().filter(r -> r.reason() == com.asteain.airline.route.ColonyLoading.Reason.LOADED).count();
        summary.setText(Component.translatable(KEY + "summary", String.format(Locale.ROOT, "%.1f", moduleView.tickTenths / 10.0), loaded, moduleView.chunks));
        empty.setText(moduleView.rows.isEmpty() ? Component.translatable(KEY + "none") : Component.empty());
        list.refreshElementPanes();
    }

    private void fill(LoadingModuleView.Row row, Pane pane) {
        pane.findPaneOfTypeByID("name", Text.class).setText(Component.literal(row.name()));
        final String reason = row.reason().name().toLowerCase(Locale.ROOT);
        pane.findPaneOfTypeByID("status", Text.class).setText(Component.translatable(KEY + "reason." + reason)
                .append("\n").append(Component.translatable(KEY + (row.running() ? "running" : "stopped")))
                .append("\n").append(Component.translatable(KEY + "size", row.chunks(), row.citizens())));
        pane.findPaneOfTypeByID("mode", Button.class).setText(Component.translatable(KEY + "mode." + row.mode().name().toLowerCase(Locale.ROOT)));
    }

    private void cycle(Button button) {
        final int index = list.getListElementIndexByPane(button);
        if (index < 0 || index >= moduleView.rows.size()) return;
        final LoadingModuleView.Row row = moduleView.rows.get(index);
        PacketDistributor.sendToServer(new LoadingOrderPayload(buildingView.getID(), row.colony(), row.mode().next().ordinal()));
    }
}
