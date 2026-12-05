package com.asteain.airline.client;

import com.asteain.airline.Airline;
import com.asteain.airline.colony.WantsModuleView;
import com.ldtteam.blockui.Pane;
import com.ldtteam.blockui.controls.Text;
import com.ldtteam.blockui.views.ScrollingList;
import com.ldtteam.blockui.views.ScrollingListContainer.RowSizeModifier;
import com.minecolonies.core.client.gui.AbstractModuleWindow;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.Font;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** The requests tab of the airfield's window: what each colony wants and the status of each item. Client only. */
public class WantsWindow extends AbstractModuleWindow<WantsModuleView> {
    private static final String KEY = "com." + Airline.MOD_ID + ".gui.wants.";
    private static final int TEXT_WIDTH = 155;
    private static final int LINE_SPACE = 1;
    private static final int WANTS_TOP = 14;
    private static final int BOTTOM_PADDING = 3;

    private record ColonyText(MutableComponent name, List<MutableComponent> wants, int textHeight) {}

    private final ScrollingList list;
    private final List<ColonyText> colonies = new ArrayList<>();
    private int shown = -1;

    public WantsWindow(WantsModuleView view) {
        super(view, ResourceLocation.fromNamespaceAndPath(Airline.MOD_ID, "gui/layouthuts/layoutwants.xml"));
        list = window.findPaneOfTypeByID("colonies", ScrollingList.class);
    }

    @Override
    public void onOpened() {
        super.onOpened();
        list.setDataProvider(new ScrollingList.DataProvider() {
            @Override
            public int getElementCount() {
                return colonies.size();
            }

            @Override
            public void modifyRowSize(int index, RowSizeModifier size) {
                size.setHeight(WANTS_TOP + colonies.get(index).textHeight() + BOTTOM_PADDING);
            }

            @Override
            public void updateElement(int index, Pane row) {
                fill(colonies.get(index), row);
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
        colonies.clear();
        for (final WantsModuleView.Row row : moduleView.rows) colonies.add(format(row));
        shown = moduleView.version;
        list.refreshElementPanes();
    }

    private ColonyText format(WantsModuleView.Row row) {
        final MutableComponent name = Component.literal(row.name());
        if (row.own()) name.append(" ").append(Component.translatable(KEY + "own"));
        final List<MutableComponent> lines = new ArrayList<>();
        if (row.wants().isEmpty()) lines.add(Component.translatable(KEY + "nothing"));
        for (final WantsModuleView.Want want : row.wants()) {
            lines.add(Component.translatable(KEY + "line", BuiltInRegistries.ITEM.get(want.item()).getDescription(), want.wanted(), want.onTheWay()));
            lines.add(Component.translatable(KEY + "status." + want.status().name().toLowerCase(Locale.ROOT)).withStyle(ChatFormatting.DARK_GRAY));
        }
        if (row.more() > 0) lines.add(Component.translatable(KEY + "more", row.more()));
        final Font font = mc.font;
        final int lineCount = lines.stream().mapToInt(line -> font.split(line, TEXT_WIDTH).size()).sum();
        return new ColonyText(name, lines, lineCount * (font.lineHeight + LINE_SPACE));
    }

    private static void fill(ColonyText row, Pane pane) {
        pane.findPaneOfTypeByID("name", Text.class).setText(row.name());
        final Text wants = pane.findPaneOfTypeByID("wants", Text.class);
        wants.setSize(TEXT_WIDTH, row.textHeight());
        wants.setText(row.wants());
    }
}
