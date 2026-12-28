package com.abderrahmane.chestmemory.ui;

import com.abderrahmane.chestmemory.ModBrand;
import com.abderrahmane.chestmemory.config.ChestMemoryConfig;
import com.abderrahmane.chestmemory.data.ChestMemoryDatabase;
import com.abderrahmane.chestmemory.data.ChestMemoryStorage;
import com.abderrahmane.chestmemory.data.StoredItemEntry;
import com.abderrahmane.chestmemory.data.TrackedContainer;
import com.abderrahmane.chestmemory.data.WorldKeyResolver;
import com.abderrahmane.chestmemory.search.ActiveSearchState;
import com.abderrahmane.chestmemory.search.SearchQueryEngine;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.ConfirmLinkScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.net.URI;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Sleek, auto-focused ChestMemory storage search screen built strictly with native Minecraft 26.3
 * widgets and buttons so every click, scroll, and focus transition is rock-solid.
 */
public final class ChestMemorySearchScreen extends Screen {
    private static final int ROW_HEIGHT = 28;
    private static final int ROW_GAP = 2;
    private static final int ROW_STEP = ROW_HEIGHT + ROW_GAP;

    private enum ViewMode {
        ITEMS_LIST,
        ITEM_BREAKDOWN,
        CHESTS_LIST,
        CHEST_CONTENTS
    }

    private final ChestMemoryConfig config;
    private final ChestMemoryDatabase database;
    private final ChestMemoryStorage storage;
    private final ActiveSearchState activeSearchState;

    private EditBox searchBox;
    private String lastQuery = "";
    private SearchQueryEngine.FilterMode activeFilter = SearchQueryEngine.FilterMode.ALL_ITEMS;
    private ViewMode viewMode = ViewMode.ITEMS_LIST;
    private SearchQueryEngine.ItemSearchResult selectedItemBreakdown;
    private TrackedContainer selectedChestContents;

    private final Map<SearchQueryEngine.FilterMode, Button> filterButtons =
            new EnumMap<>(SearchQueryEngine.FilterMode.class);
    private final List<AbstractWidget> dynamicRowWidgets = new ArrayList<>();
    private Button clearHighlightButton;

    private List<SearchQueryEngine.ItemSearchResult> itemResults = List.of();
    private List<SearchQueryEngine.ChestListResult> chestResults = List.of();
    private List<StoredItemEntry> inspectedChestItems = List.of();

    private int scrollIndex;
    private int visibleRows;
    private int totalRows;

    private int panelLeft;
    private int panelWidth;
    private int listTop;
    private int listBottom;
    private int footerY;

    public ChestMemorySearchScreen(
            ChestMemoryConfig config,
            ChestMemoryDatabase database,
            ChestMemoryStorage storage,
            ActiveSearchState activeSearchState
    ) {
        super(Component.translatable("chestmemory.screen.search"));
        this.config = config;
        this.database = database;
        this.storage = storage;
        this.activeSearchState = activeSearchState;
    }

    @Override
    protected void init() {
        super.init();
        filterButtons.clear();
        dynamicRowWidgets.clear();

        panelWidth = Math.min(540, Math.max(260, width - 20));
        panelLeft = (width - panelWidth) / 2;
        footerY = height - 28;

        // Auto-focused search EditBox
        searchBox = new EditBox(
                font,
                panelLeft,
                34,
                panelWidth,
                20,
                Component.translatable("chestmemory.search.label")
        );
        searchBox.setMaxLength(100);
        searchBox.setHint(Component.translatable("chestmemory.search.placeholder"));
        searchBox.setValue(lastQuery);
        searchBox.setResponder(q -> {
            lastQuery = q;
            scrollIndex = 0;
            if (viewMode == ViewMode.ITEM_BREAKDOWN || viewMode == ViewMode.CHEST_CONTENTS) {
                viewMode = (activeFilter == SearchQueryEngine.FilterMode.REMEMBERED_CHESTS)
                        ? ViewMode.CHESTS_LIST
                        : ViewMode.ITEMS_LIST;
                selectedItemBreakdown = null;
                selectedChestContents = null;
            }
            refreshDataAndRows();
        });
        addRenderableWidget(searchBox);

        // Quick Filter Pills Row
        SearchQueryEngine.FilterMode[] modes = SearchQueryEngine.FilterMode.values();
        int pillGap = 3;
        int pillY = 59;
        int pillW = (panelWidth - pillGap * (modes.length - 1)) / modes.length;
        for (int i = 0; i < modes.length; i++) {
            SearchQueryEngine.FilterMode mode = modes[i];
            int px = panelLeft + i * (pillW + pillGap);
            int w = (i == modes.length - 1) ? (panelLeft + panelWidth - px) : pillW;
            Button pill = addRenderableWidget(Button.builder(
                    Component.translatable(mode.translationKey()),
                    b -> selectFilter(mode)
            ).bounds(px, pillY, w, 18).build());
            filterButtons.put(mode, pill);
        }

        // Scrollable native button list viewport (exact integer row fit prevents half-clipped click targets)
        int rawTop = 83;
        int rawBottom = footerY - 8;
        if (viewMode == ViewMode.ITEM_BREAKDOWN || viewMode == ViewMode.CHEST_CONTENTS) {
            rawTop += 24;
        }
        int avail = Math.max(ROW_HEIGHT, rawBottom - rawTop);
        visibleRows = Math.max(2, avail / ROW_STEP);
        listTop = rawTop;
        listBottom = listTop + visibleRows * ROW_STEP - ROW_GAP;

        // Bottom Bar Controls
        int btnH = 20;
        int clearW = Math.min(96, Math.max(72, panelWidth / 5));
        int settingsW = 66;
        int doneW = 54;
        int discordW = 56;

        clearHighlightButton = addRenderableWidget(Button.builder(
                Component.translatable("chestmemory.button.clear_highlight"),
                b -> {
                    activeSearchState.clear();
                    updateClearButtonState();
                }
        ).bounds(panelLeft, footerY, clearW, btnH).tooltip(
                Tooltip.create(Component.translatable("chestmemory.tooltip.clear_highlight"))
        ).build());

        addRenderableWidget(Button.builder(
                Component.translatable("chestmemory.button.settings"),
                b -> {
                    if (minecraft != null) {
                        minecraft.gui.setScreen(new ChestMemorySettingsScreen(this, config));
                    }
                }
        ).bounds(panelLeft + clearW + 4, footerY, settingsW, btnH).build());

        addRenderableWidget(Button.builder(
                Component.translatable("chestmemory.button.done"),
                b -> onClose()
        ).bounds(panelLeft + clearW + settingsW + 8, footerY, doneW, btnH).build());

        // Bottom-right Discord button (author credit rendered cleanly to its left)
        addRenderableWidget(Button.builder(
                Component.translatable("chestmemory.button.discord"),
                b -> ConfirmLinkScreen.confirmLinkNow(this, URI.create(ModBrand.DISCORD_URL))
        ).bounds(panelLeft + panelWidth - discordW, footerY, discordW, btnH).tooltip(
                Tooltip.create(Component.translatable("chestmemory.tooltip.discord", ModBrand.DISCORD_URL))
        ).build());

        updateFilterButtonStates();
        updateClearButtonState();
        refreshDataAndRows();

        setInitialFocus(searchBox);
        searchBox.setFocused(true);
    }

    private void selectFilter(SearchQueryEngine.FilterMode mode) {
        activeFilter = mode;
        selectedItemBreakdown = null;
        selectedChestContents = null;
        viewMode = (mode == SearchQueryEngine.FilterMode.REMEMBERED_CHESTS)
                ? ViewMode.CHESTS_LIST
                : ViewMode.ITEMS_LIST;
        scrollIndex = 0;
        recomputeViewportBounds();
        updateFilterButtonStates();
        refreshDataAndRows();
    }

    private void recomputeViewportBounds() {
        int rawTop = 83;
        if (viewMode == ViewMode.ITEM_BREAKDOWN || viewMode == ViewMode.CHEST_CONTENTS) {
            rawTop += 24;
        }
        int rawBottom = footerY - 8;
        int avail = Math.max(ROW_HEIGHT, rawBottom - rawTop);
        visibleRows = Math.max(2, avail / ROW_STEP);
        listTop = rawTop;
        listBottom = listTop + visibleRows * ROW_STEP - ROW_GAP;
    }

    private void updateFilterButtonStates() {
        for (Map.Entry<SearchQueryEngine.FilterMode, Button> e : filterButtons.entrySet()) {
            e.getValue().active = (e.getKey() != activeFilter);
        }
    }

    private void updateClearButtonState() {
        if (clearHighlightButton != null) {
            clearHighlightButton.active = activeSearchState.isActive();
        }
    }

    private void refreshDataAndRows() {
        BlockPos playerPos = (minecraft != null && minecraft.player != null)
                ? minecraft.player.blockPosition()
                : BlockPos.ZERO;
        String dimId = (minecraft != null && minecraft.level != null)
                ? WorldKeyResolver.resolveDimensionId(minecraft.level)
                : "overworld";

        if (viewMode == ViewMode.ITEM_BREAKDOWN && selectedItemBreakdown != null) {
            // Re-query to reflect any forgotten/pruned chests cleanly
            List<SearchQueryEngine.ItemSearchResult> latest = SearchQueryEngine.queryItems(
                    database,
                    config,
                    selectedItemBreakdown.itemId,
                    SearchQueryEngine.FilterMode.NEAREST_FIRST,
                    playerPos,
                    dimId
            );
            SearchQueryEngine.ItemSearchResult matched = null;
            for (SearchQueryEngine.ItemSearchResult r : latest) {
                if (r.itemId.equals(selectedItemBreakdown.itemId)
                        && r.displayName.equals(selectedItemBreakdown.displayName)
                        && r.anyFromShulker == selectedItemBreakdown.anyFromShulker) {
                    matched = r;
                    break;
                }
            }
            if (matched == null && !latest.isEmpty()) {
                for (SearchQueryEngine.ItemSearchResult r : latest) {
                    if (r.itemId.equals(selectedItemBreakdown.itemId)) {
                        matched = r;
                        break;
                    }
                }
            }
            if (matched == null || matched.containers.isEmpty()) {
                selectedItemBreakdown = null;
                viewMode = ViewMode.ITEMS_LIST;
                recomputeViewportBounds();
                itemResults = SearchQueryEngine.queryItems(database, config, lastQuery, activeFilter, playerPos, dimId);
                totalRows = itemResults.size();
            } else {
                selectedItemBreakdown = matched;
                totalRows = matched.containers.size();
            }
        } else if (viewMode == ViewMode.CHEST_CONTENTS && selectedChestContents != null) {
            TrackedContainer fresh = database.getByKey(selectedChestContents.canonicalKey());
            if (fresh == null) {
                selectedChestContents = null;
                viewMode = ViewMode.CHESTS_LIST;
                recomputeViewportBounds();
                chestResults = SearchQueryEngine.queryChests(database, config, lastQuery, playerPos, dimId);
                totalRows = chestResults.size();
            } else {
                selectedChestContents = fresh;
                inspectedChestItems = fresh.items != null ? fresh.items : List.of();
                totalRows = inspectedChestItems.size();
            }
        } else if (viewMode == ViewMode.CHESTS_LIST) {
            chestResults = SearchQueryEngine.queryChests(database, config, lastQuery, playerPos, dimId);
            totalRows = chestResults.size();
        } else {
            itemResults = SearchQueryEngine.queryItems(database, config, lastQuery, activeFilter, playerPos, dimId);
            totalRows = itemResults.size();
        }

        int maxScroll = Math.max(0, totalRows - visibleRows);
        scrollIndex = Math.max(0, Math.min(scrollIndex, maxScroll));
        rebuildDynamicRowWidgets();
    }

    private void rebuildDynamicRowWidgets() {
        for (AbstractWidget w : dynamicRowWidgets) {
            removeWidget(w);
        }
        dynamicRowWidgets.clear();

        int scrollbarPad = (totalRows > visibleRows) ? 8 : 0;
        int rowX = panelLeft + 4;
        int rowW = panelWidth - 8 - scrollbarPad;

        if (viewMode == ViewMode.ITEM_BREAKDOWN && selectedItemBreakdown != null) {
            int subY = listTop - 24;
            Button backBtn = addTrackedRowWidget(Button.builder(
                    Component.translatable("chestmemory.button.back"),
                    b -> {
                        selectedItemBreakdown = null;
                        viewMode = ViewMode.ITEMS_LIST;
                        scrollIndex = 0;
                        recomputeViewportBounds();
                        refreshDataAndRows();
                    }
            ).bounds(panelLeft, subY, 64, 20).build());
            backBtn.active = true;

            addTrackedRowWidget(Button.builder(
                    Component.translatable("chestmemory.button.highlight_all"),
                    b -> activateItemSearchAndClose(selectedItemBreakdown)
            ).bounds(panelLeft + panelWidth - 84, subY, 84, 20).build());

            int end = Math.min(selectedItemBreakdown.containers.size(), scrollIndex + visibleRows);
            for (int idx = scrollIndex; idx < end; idx++) {
                int y = listTop + (idx - scrollIndex) * ROW_STEP;
                SearchQueryEngine.ContainerMatch match = selectedItemBreakdown.containers.get(idx);
                buildBreakdownRow(rowX, y, rowW, match);
            }
            return;
        }

        if (viewMode == ViewMode.CHEST_CONTENTS && selectedChestContents != null) {
            int subY = listTop - 24;
            addTrackedRowWidget(Button.builder(
                    Component.translatable("chestmemory.button.back"),
                    b -> {
                        selectedChestContents = null;
                        viewMode = ViewMode.CHESTS_LIST;
                        scrollIndex = 0;
                        recomputeViewportBounds();
                        refreshDataAndRows();
                    }
            ).bounds(panelLeft, subY, 64, 20).build());

            addTrackedRowWidget(Button.builder(
                    Component.translatable("chestmemory.button.highlight"),
                    b -> activateSingleContainerAndClose(selectedChestContents, selectedChestContents.totalItemCount())
            ).bounds(panelLeft + panelWidth - 126, subY, 66, 20).build());

            addTrackedRowWidget(Button.builder(
                    Component.translatable("chestmemory.button.forget"),
                    b -> {
                        forgetContainer(selectedChestContents.canonicalKey());
                        selectedChestContents = null;
                        viewMode = ViewMode.CHESTS_LIST;
                        recomputeViewportBounds();
                        refreshDataAndRows();
                    }
            ).bounds(panelLeft + panelWidth - 56, subY, 56, 20).build());

            int end = Math.min(inspectedChestItems.size(), scrollIndex + visibleRows);
            for (int idx = scrollIndex; idx < end; idx++) {
                int y = listTop + (idx - scrollIndex) * ROW_STEP;
                StoredItemEntry entry = inspectedChestItems.get(idx);
                buildChestItemRow(rowX, y, rowW, entry);
            }
            return;
        }

        if (viewMode == ViewMode.CHESTS_LIST) {
            int end = Math.min(chestResults.size(), scrollIndex + visibleRows);
            for (int idx = scrollIndex; idx < end; idx++) {
                int y = listTop + (idx - scrollIndex) * ROW_STEP;
                SearchQueryEngine.ChestListResult chest = chestResults.get(idx);
                buildRememberedChestRow(rowX, y, rowW, chest);
            }
            return;
        }

        // Default ITEMS_LIST
        int end = Math.min(itemResults.size(), scrollIndex + visibleRows);
        for (int idx = scrollIndex; idx < end; idx++) {
            int y = listTop + (idx - scrollIndex) * ROW_STEP;
            SearchQueryEngine.ItemSearchResult res = itemResults.get(idx);
            buildItemResultRow(rowX, y, rowW, res);
        }
    }

    private void buildItemResultRow(int x, int y, int rowW, SearchQueryEngine.ItemSearchResult result) {
        int chestsBtnW = 54;
        int mainW = Math.max(120, rowW - chestsBtnW - 4);

        String chestCountText = result.containers.size() == 1
                ? Component.translatable("chestmemory.row.chest_count_one").getString()
                : Component.translatable("chestmemory.row.chest_count_many", result.containers.size()).getString();
        String distText = result.nearestMeters >= 0
                ? Component.translatable("chestmemory.row.distance", result.nearestMeters).getString()
                : Component.translatable("chestmemory.row.distance_unknown").getString();
        String summaryText = Component.translatable(
                "chestmemory.row.summary",
                result.totalCount,
                chestCountText,
                distText
        ).getString();

        ItemRowButton mainBtn = new ItemRowButton(
                x, y, mainW, ROW_HEIGHT,
                result,
                summaryText,
                b -> activateItemSearchAndClose(result)
        );
        String tooltipLine = buildItemTooltipText(result);
        mainBtn.setTooltip(Tooltip.create(Component.literal(tooltipLine)));
        addTrackedRowWidget(mainBtn);

        addTrackedRowWidget(Button.builder(
                Component.translatable("chestmemory.button.chests"),
                b -> {
                    selectedItemBreakdown = result;
                    viewMode = ViewMode.ITEM_BREAKDOWN;
                    scrollIndex = 0;
                    recomputeViewportBounds();
                    refreshDataAndRows();
                }
        ).bounds(x + mainW + 4, y + 4, chestsBtnW, 20).build());
    }

    private void buildBreakdownRow(int x, int y, int rowW, SearchQueryEngine.ContainerMatch match) {
        int forgetW = 50;
        int highlightW = 62;
        int mainW = Math.max(100, rowW - forgetW - highlightW - 8);

        TrackedContainer container = match.container;
        String distText = match.distanceMeters >= 0
                ? Component.translatable("chestmemory.row.distance", match.distanceMeters).getString()
                : Component.translatable("chestmemory.row.distance_unknown").getString();

        addTrackedRowWidget(new ContainerRowButton(
                x, y, mainW, ROW_HEIGHT,
                container,
                "x" + match.itemCount + " • " + distText,
                match.fromShulker,
                match.shulkerColor,
                b -> activateSingleContainerAndClose(container, match.itemCount)
        ));

        addTrackedRowWidget(Button.builder(
                Component.translatable("chestmemory.button.highlight"),
                b -> activateSingleContainerAndClose(container, match.itemCount)
        ).bounds(x + mainW + 4, y + 4, highlightW, 20).build());

        addTrackedRowWidget(Button.builder(
                Component.translatable("chestmemory.button.forget"),
                b -> {
                    forgetContainer(container.canonicalKey());
                    refreshDataAndRows();
                }
        ).bounds(x + mainW + 4 + highlightW + 4, y + 4, forgetW, 20).tooltip(
                Tooltip.create(Component.translatable("chestmemory.tooltip.forget_chest"))
        ).build());
    }

    private void buildRememberedChestRow(int x, int y, int rowW, SearchQueryEngine.ChestListResult chestResult) {
        int forgetW = 50;
        int highlightW = 62;
        int mainW = Math.max(100, rowW - forgetW - highlightW - 8);

        TrackedContainer container = chestResult.container;
        String distText = chestResult.distanceMeters >= 0
                ? Component.translatable("chestmemory.row.distance", chestResult.distanceMeters).getString()
                : Component.translatable("chestmemory.row.distance_unknown").getString();
        String summary = Component.translatable(
                "chestmemory.row.chest_summary",
                chestResult.stackCount,
                chestResult.totalItemCount
        ).getString() + " • " + distText;

        addTrackedRowWidget(new ContainerRowButton(
                x, y, mainW, ROW_HEIGHT,
                container,
                summary,
                false,
                "",
                b -> {
                    selectedChestContents = container;
                    viewMode = ViewMode.CHEST_CONTENTS;
                    scrollIndex = 0;
                    recomputeViewportBounds();
                    refreshDataAndRows();
                }
        ));

        addTrackedRowWidget(Button.builder(
                Component.translatable("chestmemory.button.highlight"),
                b -> activateSingleContainerAndClose(container, chestResult.totalItemCount)
        ).bounds(x + mainW + 4, y + 4, highlightW, 20).build());

        addTrackedRowWidget(Button.builder(
                Component.translatable("chestmemory.button.forget"),
                b -> {
                    forgetContainer(container.canonicalKey());
                    refreshDataAndRows();
                }
        ).bounds(x + mainW + 4 + highlightW + 4, y + 4, forgetW, 20).tooltip(
                Tooltip.create(Component.translatable("chestmemory.tooltip.forget_chest"))
        ).build());
    }

    private void buildChestItemRow(int x, int y, int rowW, StoredItemEntry entry) {
        Item item = entry.resolveItem();
        ItemStack icon = item != Items.AIR ? new ItemStack(item) : ItemStack.EMPTY;
        if (!icon.isEmpty() && entry.isEnchanted()) {
            icon.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
        }
        String name = (entry.customName != null && !entry.customName.isBlank())
                ? entry.customName
                : (item != Items.AIR ? item.getName(icon).getString() : entry.itemId);

        addTrackedRowWidget(new SimpleEntryRowButton(
                x, y, rowW, ROW_HEIGHT,
                icon,
                name,
                entry.enchantments,
                entry.fromShulker,
                entry.shulkerColor,
                "x" + entry.totalCount,
                b -> {
                    if (minecraft == null || minecraft.level == null || minecraft.player == null) {
                        return;
                    }
                    String dimId = WorldKeyResolver.resolveDimensionId(minecraft.level);
                    SearchQueryEngine.ItemSearchResult exact = SearchQueryEngine.queryForExactItem(
                            database,
                            config,
                            item,
                            minecraft.player.blockPosition(),
                            dimId
                    );
                    if (exact != null) {
                        activateItemSearchAndClose(exact);
                    }
                }
        ));
    }

    private <T extends AbstractWidget> T addTrackedRowWidget(T widget) {
        dynamicRowWidgets.add(widget);
        return addRenderableWidget(widget);
    }

    private void activateItemSearchAndClose(SearchQueryEngine.ItemSearchResult result) {
        if (minecraft == null || minecraft.level == null) {
            return;
        }
        String dimId = WorldKeyResolver.resolveDimensionId(minecraft.level);
        activeSearchState.activateFromItemResult(result, dimId, database.getVersion());
        if (minecraft.player != null && activeSearchState.isActive()) {
            String chestText = activeSearchState.targetCount() == 1
                    ? Component.translatable("chestmemory.row.chest_count_one").getString()
                    : Component.translatable("chestmemory.row.chest_count_many", activeSearchState.targetCount()).getString();
            minecraft.player.sendOverlayMessage(Component.translatable(
                    "chestmemory.message.tracking_started",
                    result.displayName,
                    chestText
            ));
        }
        onClose();
    }

    private void activateSingleContainerAndClose(TrackedContainer container, int count) {
        if (minecraft == null || minecraft.level == null) {
            return;
        }
        String dimId = WorldKeyResolver.resolveDimensionId(minecraft.level);
        String label = (selectedItemBreakdown != null)
                ? selectedItemBreakdown.displayName
                : container.resolveDisplayTitle();
        ItemStack icon = (selectedItemBreakdown != null && !selectedItemBreakdown.iconStack.isEmpty())
                ? selectedItemBreakdown.iconStack
                : container.createContainerIconStack();

        activeSearchState.activateSingleContainer(
                container,
                label,
                icon,
                count,
                dimId,
                database.getVersion()
        );
        onClose();
    }

    private void forgetContainer(String key) {
        if (database.removeContainerByKey(key)) {
            storage.markContainerRemoved(key);
            updateClearButtonState();
        }
    }

    private static String buildItemTooltipText(SearchQueryEngine.ItemSearchResult result) {
        StringBuilder sb = new StringBuilder(result.displayName);
        if (!result.enchantSummary.isEmpty()) {
            sb.append(" [").append(String.join(", ", result.enchantSummary)).append("]");
        }
        if (result.anyFromShulker) {
            sb.append(" ").append(formatShulkerBadge(result.shulkerColor));
        }
        return sb.toString();
    }

    private static String formatShulkerBadge(String shulkerColor) {
        if (shulkerColor != null && !shulkerColor.isBlank() && !"undyed".equals(shulkerColor)) {
            return Component.translatable("chestmemory.badge.shulker_colored", shulkerColor).getString();
        }
        return Component.translatable("chestmemory.badge.shulker").getString();
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        graphics.fill(0, 0, width, height, 0xCC070B0E);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        // Header Bar
        graphics.fill(0, 0, width, 30, ModBrand.COLOR_PANEL_DARK);
        graphics.fill(0, 29, width, 30, ModBrand.COLOR_BORDER_PRIMARY);

        graphics.text(font, title, panelLeft, 6, ModBrand.COLOR_ACCENT_EMERALD, true);

        String dimName = (minecraft != null && minecraft.level != null)
                ? WorldKeyResolver.formatDimensionName(WorldKeyResolver.resolveDimensionId(minecraft.level))
                : WorldKeyResolver.formatDimensionName("overworld");
        int count = database.getTotalDisplayCount(config.rememberEnderChest);
        String subtitle = count == 1
                ? Component.translatable("chestmemory.subtitle.chests_remembered_single", dimName).getString()
                : Component.translatable("chestmemory.subtitle.chests_remembered", count, dimName).getString();
        graphics.text(font, subtitle, panelLeft, 18, ModBrand.COLOR_TEXT_MUTED, false);

        // Optional Sub-Header Banner in Breakdown / Chest Contents View
        if (viewMode == ViewMode.ITEM_BREAKDOWN && selectedItemBreakdown != null) {
            int subY = listTop - 24;
            int bannerX = panelLeft + 68;
            int bannerW = Math.max(40, panelWidth - 68 - 88);
            graphics.fill(bannerX, subY, bannerX + bannerW, subY + 20, ModBrand.COLOR_PANEL_ELEVATED);
            graphics.outline(bannerX, subY, bannerW, 20, ModBrand.COLOR_BORDER_CYAN);
            if (!selectedItemBreakdown.iconStack.isEmpty()) {
                graphics.item(selectedItemBreakdown.iconStack, bannerX + 3, subY + 2);
            }
            String chestCountText = selectedItemBreakdown.containers.size() == 1
                    ? Component.translatable("chestmemory.row.chest_count_one").getString()
                    : Component.translatable("chestmemory.row.chest_count_many", selectedItemBreakdown.containers.size()).getString();
            String headerText = Component.translatable(
                    "chestmemory.breakdown.header",
                    selectedItemBreakdown.displayName,
                    chestCountText,
                    selectedItemBreakdown.totalCount
            ).getString();
            int textX = bannerX + (selectedItemBreakdown.iconStack.isEmpty() ? 6 : 22);
            String fitted = fitText(font, headerText, Math.max(20, bannerW - 26));
            graphics.text(font, fitted, textX, subY + 6, ModBrand.COLOR_TEXT_PRIMARY, false);
        } else if (viewMode == ViewMode.CHEST_CONTENTS && selectedChestContents != null) {
            int subY = listTop - 24;
            int bannerX = panelLeft + 68;
            int bannerW = Math.max(40, panelWidth - 68 - 130);
            graphics.fill(bannerX, subY, bannerX + bannerW, subY + 20, ModBrand.COLOR_PANEL_ELEVATED);
            graphics.outline(bannerX, subY, bannerW, 20, ModBrand.COLOR_BORDER_CYAN);
            graphics.item(selectedChestContents.createContainerIconStack(), bannerX + 3, subY + 2);
            String headerText = selectedChestContents.isEnderChest
                    ? Component.translatable("chestmemory.ender_contents.header", selectedChestContents.totalItemCount()).getString()
                    : Component.translatable(
                            "chestmemory.chest_contents.header",
                            selectedChestContents.resolveDisplayTitle(),
                            selectedChestContents.x,
                            selectedChestContents.y,
                            selectedChestContents.z,
                            selectedChestContents.totalItemCount()
                    ).getString();
            String fitted = fitText(font, headerText, Math.max(20, bannerW - 26));
            graphics.text(font, fitted, bannerX + 22, subY + 6, ModBrand.COLOR_TEXT_PRIMARY, false);
        }

        // Scrollable List Frame
        int frameTop = listTop - 2;
        int frameBottom = listBottom + 2;
        graphics.fill(panelLeft, frameTop, panelLeft + panelWidth, frameBottom, ModBrand.COLOR_PANEL_OBSIDIAN);
        graphics.outline(panelLeft, frameTop, panelWidth, frameBottom - frameTop, ModBrand.COLOR_BORDER_SUBTLE);

        // Empty state
        if (totalRows == 0) {
            String emptyKey = (viewMode == ViewMode.CHESTS_LIST)
                    ? "chestmemory.empty.chests"
                    : "chestmemory.empty.items";
            graphics.centeredText(
                    font,
                    Component.translatable(emptyKey),
                    panelLeft + panelWidth / 2,
                    frameTop + (frameBottom - frameTop) / 2 - 4,
                    ModBrand.COLOR_TEXT_MUTED
            );
        }

        // Scrollbar indicator
        if (totalRows > visibleRows) {
            int trackX = panelLeft + panelWidth - 6;
            int trackTop = listTop;
            int trackH = Math.max(12, listBottom - listTop);
            graphics.fill(trackX, trackTop, trackX + 3, trackTop + trackH, 0x551F2C36);
            int thumbH = Math.max(14, (int) ((visibleRows / (float) totalRows) * trackH));
            int maxScroll = Math.max(1, totalRows - visibleRows);
            int thumbY = trackTop + Math.round((scrollIndex / (float) maxScroll) * (trackH - thumbH));
            graphics.fill(trackX, thumbY, trackX + 3, thumbY + thumbH, ModBrand.COLOR_ACCENT_CYAN);
        }

        // Bottom Bar + abdou dev credit right beside Discord button
        int barTop = footerY - 4;
        graphics.fill(0, barTop, width, height, ModBrand.COLOR_PANEL_DARK);
        graphics.fill(0, barTop, width, barTop + 1, ModBrand.COLOR_BORDER_PRIMARY);

        String credit = Component.translatable("chestmemory.footer.author", ModBrand.AUTHOR_NAME).getString();
        int creditX = panelLeft + panelWidth - 56 - 6 - font.width(credit);
        int leftLimit = panelLeft + Math.min(96, Math.max(72, panelWidth / 5)) + 66 + 54 + 16;
        if (creditX >= leftLimit) {
            graphics.text(font, credit, creditX, footerY + 6, ModBrand.COLOR_TEXT_MUTED, false);
        }

        super.extractRenderState(graphics, mouseX, mouseY, partialTick);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (mouseX >= panelLeft && mouseX <= panelLeft + panelWidth && mouseY >= listTop - 2 && mouseY <= listBottom + 2) {
            if (totalRows > visibleRows && scrollY != 0) {
                int step = scrollY > 0 ? -1 : 1;
                int maxScroll = Math.max(0, totalRows - visibleRows);
                int next = Math.max(0, Math.min(maxScroll, scrollIndex + step));
                if (next != scrollIndex) {
                    scrollIndex = next;
                    rebuildDynamicRowWidgets();
                }
                return true;
            }
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void onClose() {
        if (minecraft != null) {
            minecraft.gui.setScreen(null);
        }
    }

    private static String fitText(Font font, String text, int maxWidth) {
        if (text == null || text.isEmpty() || maxWidth <= 0) {
            return "";
        }
        if (font.width(text) <= maxWidth) {
            return text;
        }
        int ellW = font.width("...");
        if (maxWidth <= ellW) {
            return font.plainSubstrByWidth(text, maxWidth);
        }
        return font.plainSubstrByWidth(text, maxWidth - ellW) + "...";
    }

    // -------------------------------------------------------------------------
    // Native Button Subclasses for 100% Reliable Clicks, Focus, Hover & Sound
    // -------------------------------------------------------------------------

    private final class ItemRowButton extends Button {
        private final SearchQueryEngine.ItemSearchResult result;
        private final String summaryText;

        ItemRowButton(
                int x, int y, int width, int height,
                SearchQueryEngine.ItemSearchResult result,
                String summaryText,
                OnPress onPress
        ) {
            super(x, y, width, height, Component.literal(result.displayName), onPress, DEFAULT_NARRATION);
            this.result = result;
            this.summaryText = summaryText;
        }

        @Override
        protected void extractContents(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
            boolean hovered = isHoveredOrFocused();
            graphics.fill(getX(), getY(), getX() + width, getY() + height,
                    hovered ? ModBrand.COLOR_ROW_HOVER : ModBrand.COLOR_ROW_IDLE);
            graphics.outline(getX(), getY(), width, height,
                    hovered ? ModBrand.COLOR_ACCENT_EMERALD : ModBrand.COLOR_BORDER_SUBTLE);

            if (!result.iconStack.isEmpty()) {
                graphics.item(result.iconStack, getX() + 5, getY() + 6);
            }

            int sumW = font.width(summaryText);
            int sumX = getX() + width - sumW - 6;
            int sumY = getY() + (height - font.lineHeight) / 2;
            graphics.text(font, summaryText, sumX, sumY, ModBrand.COLOR_ACCENT_CYAN, false);

            int textX = getX() + 26;
            int maxLeftW = Math.max(24, sumX - textX - 6);

            String badge = result.anyFromShulker ? formatShulkerBadge(result.shulkerColor) : "";
            int badgeW = !badge.isEmpty() ? font.width(badge) + 8 : 0;

            String titleLine = fitText(font, result.displayName, Math.max(20, maxLeftW - badgeW));
            int titleColor = result.enchanted ? ModBrand.COLOR_ACCENT_GOLD : ModBrand.COLOR_TEXT_PRIMARY;
            boolean twoLine = !result.enchantSummary.isEmpty();
            int titleY = twoLine ? getY() + 4 : getY() + (height - font.lineHeight) / 2;
            graphics.text(font, titleLine, textX, titleY, titleColor, false);

            if (!badge.isEmpty()) {
                int bx = textX + font.width(titleLine) + 5;
                int bw = font.width(badge) + 6;
                if (bx + bw <= sumX - 4) {
                    graphics.fill(bx, titleY - 1, bx + bw, titleY + font.lineHeight + 1, ModBrand.COLOR_SHULKER_BG);
                    graphics.text(font, badge, bx + 3, titleY, ModBrand.COLOR_SHULKER_BADGE, false);
                }
            }

            if (twoLine) {
                String enchText = fitText(font, String.join(", ", result.enchantSummary), maxLeftW);
                graphics.text(font, enchText, textX, getY() + 15, ModBrand.COLOR_TEXT_MUTED, false);
            }
        }
    }

    private final class ContainerRowButton extends Button {
        private final TrackedContainer container;
        private final ItemStack containerIcon;
        private final String rightSummary;
        private final boolean fromShulker;
        private final String shulkerColor;

        ContainerRowButton(
                int x, int y, int width, int height,
                TrackedContainer container,
                String rightSummary,
                boolean fromShulker,
                String shulkerColor,
                OnPress onPress
        ) {
            super(x, y, width, height, Component.literal(container.resolveDisplayTitle()), onPress, DEFAULT_NARRATION);
            this.container = container;
            this.containerIcon = container.createContainerIconStack();
            this.rightSummary = rightSummary;
            this.fromShulker = fromShulker;
            this.shulkerColor = shulkerColor;
        }

        @Override
        protected void extractContents(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
            boolean hovered = isHoveredOrFocused();
            graphics.fill(getX(), getY(), getX() + width, getY() + height,
                    hovered ? ModBrand.COLOR_ROW_HOVER : ModBrand.COLOR_ROW_IDLE);
            graphics.outline(getX(), getY(), width, height,
                    hovered ? ModBrand.COLOR_ACCENT_CYAN : ModBrand.COLOR_BORDER_SUBTLE);

            if (!containerIcon.isEmpty()) {
                graphics.item(containerIcon, getX() + 5, getY() + 6);
            }

            int sumW = font.width(rightSummary);
            int sumX = getX() + width - sumW - 6;
            graphics.text(font, rightSummary, sumX, getY() + (height - font.lineHeight) / 2,
                    ModBrand.COLOR_ACCENT_EMERALD, false);

            int textX = getX() + 26;
            int maxLeftW = Math.max(24, sumX - textX - 6);

            String title = container.resolveDisplayTitle();
            if (container.hasSecondPos) {
                title += " " + Component.translatable("chestmemory.badge.double_chest").getString();
            } else if (container.isEnderChest) {
                title += " " + Component.translatable("chestmemory.badge.ender_chest").getString();
            }
            if (fromShulker) {
                title += " " + formatShulkerBadge(shulkerColor);
            }

            String fittedTitle = fitText(font, title, maxLeftW);
            graphics.text(font, fittedTitle, textX, getY() + 4, ModBrand.COLOR_TEXT_PRIMARY, false);

            String coordsText = container.isEnderChest
                    ? (container.lastKnownDimension.isEmpty()
                            ? Component.translatable("chestmemory.row.distance_unknown").getString()
                            : WorldKeyResolver.formatDimensionName(container.lastKnownDimension)
                                    + " (" + container.x + ", " + container.y + ", " + container.z + ")")
                    : "(" + container.x + ", " + container.y + ", " + container.z + ")";
            String fittedCoords = fitText(font, coordsText, maxLeftW);
            graphics.text(font, fittedCoords, textX, getY() + 15, ModBrand.COLOR_TEXT_MUTED, false);
        }
    }

    private final class SimpleEntryRowButton extends Button {
        private final ItemStack icon;
        private final String name;
        private final List<String> enchantments;
        private final boolean fromShulker;
        private final String shulkerColor;
        private final String countLabel;

        SimpleEntryRowButton(
                int x, int y, int width, int height,
                ItemStack icon,
                String name,
                List<String> enchantments,
                boolean fromShulker,
                String shulkerColor,
                String countLabel,
                OnPress onPress
        ) {
            super(x, y, width, height, Component.literal(name), onPress, DEFAULT_NARRATION);
            this.icon = icon;
            this.name = name;
            this.enchantments = enchantments != null ? enchantments : List.of();
            this.fromShulker = fromShulker;
            this.shulkerColor = shulkerColor;
            this.countLabel = countLabel;
        }

        @Override
        protected void extractContents(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
            boolean hovered = isHoveredOrFocused();
            graphics.fill(getX(), getY(), getX() + width, getY() + height,
                    hovered ? ModBrand.COLOR_ROW_HOVER : ModBrand.COLOR_ROW_IDLE);
            graphics.outline(getX(), getY(), width, height,
                    hovered ? ModBrand.COLOR_ACCENT_EMERALD : ModBrand.COLOR_BORDER_SUBTLE);

            if (!icon.isEmpty()) {
                graphics.item(icon, getX() + 5, getY() + 6);
            }

            int sumW = font.width(countLabel);
            int sumX = getX() + width - sumW - 8;
            graphics.text(font, countLabel, sumX, getY() + (height - font.lineHeight) / 2,
                    ModBrand.COLOR_ACCENT_CYAN, false);

            int textX = getX() + 26;
            int maxLeftW = Math.max(24, sumX - textX - 6);
            String badge = fromShulker ? formatShulkerBadge(shulkerColor) : "";
            int badgeW = !badge.isEmpty() ? font.width(badge) + 8 : 0;

            boolean twoLine = !enchantments.isEmpty();
            int titleY = twoLine ? getY() + 4 : getY() + (height - font.lineHeight) / 2;
            String fittedName = fitText(font, name, Math.max(20, maxLeftW - badgeW));
            int titleColor = twoLine ? ModBrand.COLOR_ACCENT_GOLD : ModBrand.COLOR_TEXT_PRIMARY;
            graphics.text(font, fittedName, textX, titleY, titleColor, false);

            if (!badge.isEmpty()) {
                int bx = textX + font.width(fittedName) + 5;
                int bw = font.width(badge) + 6;
                if (bx + bw <= sumX - 4) {
                    graphics.fill(bx, titleY - 1, bx + bw, titleY + font.lineHeight + 1, ModBrand.COLOR_SHULKER_BG);
                    graphics.text(font, badge, bx + 3, titleY, ModBrand.COLOR_SHULKER_BADGE, false);
                }
            }

            if (twoLine) {
                String ench = fitText(font, String.join(", ", enchantments), maxLeftW);
                graphics.text(font, ench, textX, getY() + 15, ModBrand.COLOR_TEXT_MUTED, false);
            }
        }
    }
}
