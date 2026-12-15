package dev.trick.statsplus;

import dev.trick.statsplus.BoardConfig.Tab;
import dev.trick.statsplus.BoardConfig.Tile;
import io.papermc.paper.datacomponent.item.ResolvableProfile;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.sound.Sound;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Mannequin;
import org.bukkit.entity.Player;
import org.bukkit.entity.Pose;
import org.bukkit.entity.TextDisplay;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

final class StatsBoard {

    private static final MiniMessage MINI_MESSAGE = MiniMessage.miniMessage();
    private static final long CLICK_COOLDOWN_MS = 200L;
    private static final float HEAD_ROTATION_EPSILON = 0.5f;

    private static final float TILE_WIDTH = 1.6f;
    private static final float TILE_HEIGHT = 0.66f;
    private static final float TILE_GAP = 0.1f;
    private static final float WING_TOP_Y = 3.25f;

    private static final float TAB_Y = 0.55f;
    private static final float TAB_SCALE = 0.34f;
    private static final float TAB_HOVER_SCALE = 0.42f;
    private static final float TAB_SELECTED_SCALE = 0.48f;

    private static final EquipmentSlot[] EQUIPMENT_SLOTS = {
            EquipmentSlot.HEAD,
            EquipmentSlot.CHEST,
            EquipmentSlot.LEGS,
            EquipmentSlot.FEET,
            EquipmentSlot.HAND,
            EquipmentSlot.OFF_HAND
    };

    private final StatsPlus plugin;
    private final BoardConfig config;
    private final Player viewer;
    private final StatContext stats;
    private final Location origin;
    private final float boardYaw;
    private final float scale;
    private final Vector rightAxis;
    private final Vector upAxis = new Vector(0, 1, 0);
    private final Vector forwardAxis;

    private final List<Entity> spawnedEntities = new ArrayList<>();
    private final Map<Display, Transformation> targetTransforms = new HashMap<>();
    private final Map<Display, Integer> revealGroups = new HashMap<>();
    private final Map<TextDisplay, String> lastRenderedText = new HashMap<>();
    private final Map<UUID, ClickButton> buttons = new HashMap<>();
    private ClickButton hoveredButton;

    private TextDisplay nameDisplay;
    private TextDisplay infoDisplay;
    private TextDisplay subtitleDisplay;
    private BlockDisplay tabUnderline;
    private ItemDisplay lowerPlate;
    private ItemDisplay upperPlate;
    private Mannequin playerModel;

    private final TileView[] tileViews = new TileView[BoardConfig.MAX_TILES];
    private TabView[] tabViews;

    private int selectedTab;
    private int ticks;
    private int spinStep;
    private boolean closed;
    private boolean opening = true;
    private boolean flipping;
    private boolean modelSpawned;
    private long lastClickMs;
    private float lastHeadYaw = Float.NaN;
    private float lastHeadPitch = Float.NaN;

    StatsBoard(StatsPlus plugin, Player viewer, Location base) {
        this.plugin = plugin;
        this.config = plugin.boardConfig();
        this.viewer = viewer;
        this.stats = new StatContext(viewer);
        this.scale = (float) config.scale;

        double radians = Math.toRadians(base.getYaw());
        this.rightAxis = new Vector(-Math.cos(radians), 0, -Math.sin(radians));
        this.forwardAxis = new Vector(Math.sin(radians), 0, -Math.cos(radians));
        this.boardYaw = base.getYaw() + 180f;

        this.origin = base.clone();
        this.origin.setYaw(boardYaw);
        this.origin.setPitch(0f);
    }

    static Location inFrontOf(Player viewer, double distance) {
        Location loc = viewer.getLocation();
        double radians = Math.toRadians(loc.getYaw());
        Location placed = loc.clone().add(-Math.sin(radians) * distance, 0, Math.cos(radians) * distance);
        placed.setYaw(loc.getYaw());
        placed.setPitch(0f);
        return placed;
    }

    Player viewer() {
        return viewer;
    }

    Location origin() {
        return origin;
    }

    boolean isBroken() {
        return !closed && (nameDisplay == null || !nameDisplay.isValid() || (modelSpawned && !playerModel.isValid()));
    }

    boolean owns(Entity entity) {
        return buttons.containsKey(entity.getUniqueId()) || spawnedEntities.contains(entity);
    }

    void open() {
        buildCenter();
        for (int i = 0; i < BoardConfig.MAX_TILES; i++) {
            tileViews[i] = new TileView(i);
        }
        buildTabs();
        selectTab(0, false);
        refresh();

        if (!config.animate) {
            opening = false;
            return;
        }

        int lastGroup = 0;
        for (int group : revealGroups.values()) {
            lastGroup = Math.max(lastGroup, group);
        }

        final int maxGroup = lastGroup;
        for (int group = 0; group <= maxGroup; group++) {
            final int currentGroup = group;
            runLater(2L + group * 2L, () -> {
                if (closed) {
                    return;
                }
                for (Map.Entry<Display, Transformation> entry : targetTransforms.entrySet()) {
                    if (revealGroups.getOrDefault(entry.getKey(), 0) == currentGroup) {
                        interpolate(entry.getKey(), entry.getValue(), 6);
                    }
                }
                if (currentGroup == maxGroup) {
                    opening = false;
                }
            });
        }
    }

    void refresh() {
        if (closed || !viewer.isOnline() || !Bukkit.isOwnedByCurrentRegion(viewer)) {
            return;
        }

        Tab current = activeTab();

        String formattedName = stats.format(config.nameFormat);
        if (setDisplayText(nameDisplay, formattedName)) {
            float nameScale = BoardMath.fitTextScale(MINI_MESSAGE.stripTags(formattedName), 4.2f, 1.5f);
            Transformation existing = targetTransforms.get(nameDisplay);
            if (existing == null || Math.abs(existing.getScale().x - nameScale * scale) > 0.001f) {
                applyTransform(nameDisplay, BoardMath.text(scale, 0f, 3.55f, 0.1f, nameScale), 0);
            }
        }

        setDisplayText(infoDisplay, stats.format(applyTheme(config.infoFormat, current)));
        setDisplayText(subtitleDisplay, stats.format(applyTheme(config.subtitleFormat, current)));

        if (!flipping) {
            for (TileView tile : tileViews) {
                tile.updateText();
            }
        }
        for (TabView tab : tabViews) {
            tab.updateLabel();
        }
    }

    void tick() {
        if (closed) {
            return;
        }
        ticks++;
        Location eye = viewer.getEyeLocation();

        if (config.lookAtViewer && playerModel != null && playerModel.isValid()) {
            updateHeadTracking(eye);
        }
        if (config.spin && !opening && ticks % 20 == 0) {
            advanceSpin();
        }
        updateHover(eye);
    }

    void handleClick(UUID entityId) {
        ClickButton button = buttons.get(entityId);
        long now = System.currentTimeMillis();
        if (opening || button == null || !button.enabled || flipping || now - lastClickMs < CLICK_COOLDOWN_MS) {
            return;
        }
        lastClickMs = now;
        playSound(config.clickSound);
        button.onClick();
    }

    void close(boolean animated) {
        if (closed) {
            return;
        }
        closed = true;

        if (animated && config.animate && plugin.isEnabled()) {
            for (Map.Entry<Display, Transformation> entry : targetTransforms.entrySet()) {
                interpolate(entry.getKey(), BoardMath.shrink(entry.getValue()), 5);
            }
            if (playerModel != null) {
                playerModel.remove();
            }
            runLater(6L, this::removeAllEntities);
        } else {
            removeAllEntities();
        }
    }

    private Tab activeTab() {
        return config.tabs.get(selectedTab);
    }

    private void buildCenter() {
        nameDisplay = spawnText(0f, 3.55f, 0.1f, 1.5f);
        infoDisplay = spawnText(0f, 3.33f, 0.1f, 0.5f);
        subtitleDisplay = spawnText(0f, 2.12f, 0.1f, 0.42f);

        lowerPlate = spawnItem();
        upperPlate = spawnItem();
        lowerPlate.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.NONE);
        upperPlate.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.NONE);
        lowerPlate.setItemStack(blockItemStack(config.pedestalBlock));

        applyTransform(lowerPlate, BoardMath.plate(scale, 1.1f, 0f, 0.12f, 0f), 0);
        applyTransform(upperPlate, BoardMath.plate(scale, 0.8f, 0.12f, 0.05f, 0f), 0);

        Location modelLoc = toWorld(0f, 0.17f, 0f);
        modelLoc.setYaw(boardYaw);

        playerModel = origin.getWorld().spawn(modelLoc, Mannequin.class, mannequin -> {
            prepareEntity(mannequin);
            mannequin.setGravity(false);
            mannequin.setInvulnerable(true);
            mannequin.setSilent(true);
            mannequin.setImmovable(true);
            mannequin.setCollidable(false);
            mannequin.setDescription(null);
            mannequin.setCustomNameVisible(false);
            mannequin.setPose(Pose.STANDING);
            mannequin.setProfile(ResolvableProfile.resolvableProfile(viewer.getPlayerProfile()));
            mannequin.setBodyYaw(boardYaw);

            AttributeInstance scaleAttr = mannequin.getAttribute(Attribute.SCALE);
            if (scaleAttr != null) {
                scaleAttr.setBaseValue(scale);
            }

            if (config.copyEquipment) {
                copyViewerEquipment(mannequin);
            }
        });

        trackEntity(playerModel);
        modelSpawned = playerModel.isValid();
        if (!modelSpawned) {
            plugin.getLogger().warning("Player model spawn was cancelled at "
                    + modelLoc.getWorld().getName() + " "
                    + modelLoc.getBlockX() + ", " + modelLoc.getBlockY() + ", " + modelLoc.getBlockZ()
                    + ". Check if a protection plugin is blocking Mannequin entities.");
        }
    }

    private void copyViewerEquipment(Mannequin mannequin) {
        EntityEquipment source = viewer.getEquipment();
        EntityEquipment dest = mannequin.getEquipment();
        for (EquipmentSlot slot : EQUIPMENT_SLOTS) {
            dest.setItem(slot, source.getItem(slot).clone());
            dest.setDropChance(slot, 0f);
        }
    }

    private void buildTabs() {
        tabUnderline = spawnBlock(Material.RED_CONCRETE);
        applyTransform(tabUnderline, BoardMath.box(scale, 0f, 0f, 0f, 0f, 0f, 0f), 0);

        int count = Math.min(BoardConfig.MAX_TABS, config.tabs.size());
        tabViews = new TabView[count];
        for (int i = 0; i < count; i++) {
            tabViews[i] = new TabView(i, BoardMath.tabX(i, count));
        }
    }

    private void selectTab(int index, boolean animated) {
        selectedTab = index;
        Tab current = activeTab();
        stats.setPeriod(current.period());

        for (int i = 0; i < tabViews.length; i++) {
            tabViews[i].setSelected(i == index);
        }

        float underlineX = tabViews[index].x;
        tabUnderline.setBlock(current.accent().createBlockData());
        applyTransform(
                tabUnderline,
                BoardMath.box(scale, underlineX - 0.2f, 0.12f, BoardMath.arcZ(underlineX) - 0.01f, 0.4f, 0.03f, 0.02f),
                4
        );
        upperPlate.setItemStack(blockItemStack(current.accent()));

        if (!animated) {
            bindAllTiles(0);
            return;
        }

        playSound(config.pageSound);
        flipping = true;
        for (TileView tile : tileViews) {
            tile.fold();
        }
        runLater(4L, () -> {
            flipping = false;
            if (closed) {
                return;
            }
            bindAllTiles(4);
            refresh();
        });
    }

    private void bindAllTiles(int interpolationTicks) {
        for (TileView tile : tileViews) {
            Tile spec = tile.index < config.tiles.size() ? config.tiles.get(tile.index) : null;
            tile.bind(spec, interpolationTicks);
        }
    }

    private void updateHeadTracking(Location eye) {
        Location headPos = playerModel.getLocation().add(0, 1.62 * scale, 0);
        Vector direction = eye.toVector().subtract(headPos.toVector());

        float lookYaw = (float) Math.toDegrees(Math.atan2(-direction.getX(), direction.getZ()));
        float lookPitch = (float) -Math.toDegrees(Math.atan2(direction.getY(), Math.hypot(direction.getX(), direction.getZ())));

        float relativeYaw = Math.max(-50f, Math.min(50f, BoardMath.wrapDegrees(lookYaw - boardYaw)));
        float clampedPitch = Math.max(-35f, Math.min(35f, lookPitch));
        float targetYaw = boardYaw + relativeYaw;

        if (!Float.isNaN(lastHeadYaw)
                && Math.abs(targetYaw - lastHeadYaw) < HEAD_ROTATION_EPSILON
                && Math.abs(clampedPitch - lastHeadPitch) < HEAD_ROTATION_EPSILON) {
            return;
        }

        lastHeadYaw = targetYaw;
        lastHeadPitch = clampedPitch;
        playerModel.setRotation(targetYaw, clampedPitch);
        playerModel.setBodyYaw(boardYaw);
    }

    private void advanceSpin() {
        spinStep++;
        float angle = (float) (spinStep * Math.PI / 2.0);
        applyTransform(lowerPlate, BoardMath.plate(scale, 1.1f, 0f, 0.12f, angle), 20);
        applyTransform(upperPlate, BoardMath.plate(scale, 0.8f, 0.12f, 0.05f, -angle), 20);
        for (TabView tab : tabViews) {
            tab.stepSpin();
        }
    }

    private void updateHover(Location eye) {
        if (opening) {
            return;
        }

        ClickButton hit = null;
        double closestSquared = Double.MAX_VALUE;
        Vector start = eye.toVector();
        Vector direction = eye.getDirection();

        for (ClickButton button : buttons.values()) {
            if (button.hitbox == null || !button.enabled) {
                continue;
            }
            RayTraceResult result = button.hitbox.rayTrace(start, direction, config.viewDistance);
            if (result == null) {
                continue;
            }
            double distSquared = result.getHitPosition().distanceSquared(start);
            if (distSquared < closestSquared) {
                closestSquared = distSquared;
                hit = button;
            }
        }

        if (hit != hoveredButton) {
            if (hoveredButton != null) {
                hoveredButton.onHover(false);
            }
            if (hit != null) {
                hit.onHover(true);
            }
            hoveredButton = hit;
        }
    }

    private void runLater(long delayTicks, Runnable action) {
        if (!plugin.isEnabled()) {
            removeAllEntities();
            return;
        }
        plugin.getServer().getRegionScheduler().runDelayed(plugin, origin, task -> action.run(), delayTicks);
    }

    private void removeAllEntities() {
        for (Entity entity : spawnedEntities) {
            if (entity.isValid()) {
                entity.remove();
            }
        }
        spawnedEntities.clear();
        buttons.clear();
        targetTransforms.clear();
        revealGroups.clear();
        lastRenderedText.clear();
        hoveredButton = null;
    }

    private Location toWorld(float x, float y, float z) {
        return origin.clone()
                .add(rightAxis.clone().multiply(x * scale))
                .add(upAxis.clone().multiply(y * scale))
                .add(forwardAxis.clone().multiply(z * scale));
    }

    private void prepareEntity(Entity entity) {
        entity.setPersistent(false);
        entity.getPersistentDataContainer().set(plugin.boardTagKey(), PersistentDataType.BYTE, (byte) 1);
        entity.setVisibleByDefault(false);

        if (entity instanceof Display display) {
            display.setBillboard(Display.Billboard.FIXED);
            display.setBrightness(new Display.Brightness(15, 15));
            display.setViewRange(1.5f);
        }
    }

    private void trackEntity(Entity entity) {
        if (!entity.isValid()) {
            return;
        }
        spawnedEntities.add(entity);
        viewer.showEntity(plugin, entity);
    }

    private BlockDisplay spawnBlock(Material material) {
        BlockDisplay display = origin.getWorld().spawn(origin, BlockDisplay.class, entity -> {
            prepareEntity(entity);
            entity.setBlock(material.createBlockData());
            entity.setTransformation(BoardMath.zero());
        });
        trackEntity(display);
        return display;
    }

    private ItemDisplay spawnItem() {
        ItemDisplay display = origin.getWorld().spawn(origin, ItemDisplay.class, entity -> {
            prepareEntity(entity);
            entity.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.FIXED);
            entity.setTransformation(BoardMath.zero());
        });
        trackEntity(display);
        return display;
    }

    private TextDisplay spawnText(float x, float y, float z, float textScale) {
        TextDisplay display = origin.getWorld().spawn(origin, TextDisplay.class, entity -> {
            prepareEntity(entity);
            entity.setAlignment(TextDisplay.TextAlignment.CENTER);
            entity.setBackgroundColor(Color.fromARGB(0, 0, 0, 0));
            entity.setShadowed(true);
            entity.setLineWidth(1000);
            entity.setTransformation(BoardMath.zero());
        });
        trackEntity(display);
        if (textScale > 0f) {
            applyTransform(display, BoardMath.text(scale, x, y, z, textScale), 0);
        }
        return display;
    }

    private void spawnButton(float x, float y, float z, float width, float height, ClickButton button) {
        Interaction hitbox = origin.getWorld().spawn(toWorld(x, y, z), Interaction.class, entity -> {
            prepareEntity(entity);
            entity.setInteractionWidth(width * scale);
            entity.setInteractionHeight(height * scale);
            entity.setResponsive(true);
        });
        trackEntity(hitbox);
        if (!hitbox.isValid()) {
            return;
        }
        button.hitbox = hitbox.getBoundingBox();
        buttons.put(hitbox.getUniqueId(), button);
    }

    private boolean setDisplayText(TextDisplay display, String formatted) {
        if (formatted.equals(lastRenderedText.get(display))) {
            return false;
        }
        lastRenderedText.put(display, formatted);
        display.text(MINI_MESSAGE.deserialize(formatted));
        return true;
    }

    private void applyTransform(Display display, Transformation target, int durationTicks) {
        targetTransforms.put(display, target);
        if (opening && config.animate) {
            display.setTransformation(BoardMath.shrink(target));
        } else {
            interpolate(display, target, durationTicks);
        }
    }

    private static void interpolate(Display display, Transformation target, int durationTicks) {
        if (target == null || !display.isValid()) {
            return;
        }
        display.setInterpolationDelay(0);
        display.setInterpolationDuration(durationTicks);
        display.setTransformation(target);
    }

    private void playSound(String soundKey) {
        if (soundKey == null || soundKey.isBlank()) {
            return;
        }
        try {
            viewer.playSound(Sound.sound(Key.key(soundKey), Sound.Source.MASTER, 0.7f, 1.1f));
        } catch (Exception ignored) {
        }
    }

    private static String applyTheme(String template, Tab tab) {
        return template
                .replace("{color}", tab.colorTag())
                .replace("{period}", tab.label())
                .replace("{category}", tab.label());
    }

    private static ItemStack blockItemStack(Material material) {
        return new ItemStack(material.isItem() ? material : Material.BLACK_CONCRETE);
    }

    private final class TileView {
        final int index;
        final float side;
        final float xStart;
        final float yBottom;

        final BlockDisplay background;
        final BlockDisplay accentStrip;
        final BlockDisplay barBackground;
        final BlockDisplay barFill;
        final ItemDisplay icon;
        final TextDisplay label;
        final TextDisplay value;
        final List<Display> parts;

        Tile spec;
        float lastFill = -1f;
        float lastValueScale = -1f;

        TileView(int index) {
            this.index = index;
            this.side = index < 3 ? -1f : 1f;
            int row = index % 3;
            this.xStart = side < 0 ? -TILE_WIDTH : 0f;
            this.yBottom = WING_TOP_Y - (row + 1) * TILE_HEIGHT - row * TILE_GAP;

            this.background = spawnBlock(config.tileBlock);
            this.accentStrip = spawnBlock(Material.RED_CONCRETE);
            this.barBackground = spawnBlock(config.barBackgroundBlock);
            this.barFill = spawnBlock(Material.RED_CONCRETE);
            this.icon = spawnItem();
            this.label = spawnText(0f, 0f, 0f, 0f);
            this.value = spawnText(0f, 0f, 0f, 0f);
            this.parts = List.of(background, accentStrip, barBackground, barFill, icon, label, value);

            for (Display part : parts) {
                revealGroups.put(part, 1 + row);
            }
        }

        void bind(Tile tileSpec, int durationTicks) {
            this.spec = tileSpec;
            this.lastFill = -1f;
            this.lastValueScale = -1f;

            if (tileSpec == null) {
                for (Display part : parts) {
                    applyTransform(part, BoardMath.zero(), durationTicks);
                }
                lastRenderedText.remove(label);
                lastRenderedText.remove(value);
                label.text(Component.empty());
                value.text(Component.empty());
                icon.setItemStack(null);
                return;
            }

            icon.setItemStack(new ItemStack(tileSpec.icon()));

            Material accent = tileSpec.stripOverride() != null ? tileSpec.stripOverride() : activeTab().accent();
            accentStrip.setBlock(accent.createBlockData());
            barFill.setBlock(accent.createBlockData());

            boolean hasBar = tileSpec.barPlaceholder() != null;
            float stripX = side < 0 ? xStart + TILE_WIDTH - 0.06f : xStart;
            float iconDepth = tileSpec.icon().isBlock() ? 0.11f : 0.02f;

            applyTransform(background, BoardMath.wingBox(scale, side, xStart, yBottom, -0.05f, TILE_WIDTH, TILE_HEIGHT, 0.05f), durationTicks);
            applyTransform(accentStrip, BoardMath.wingBox(scale, side, stripX, yBottom, 0f, 0.06f, TILE_HEIGHT, 0.012f), durationTicks);
            applyTransform(icon, BoardMath.wingItem(scale, side, iconX(), yBottom + TILE_HEIGHT / 2f, iconDepth, 0.42f, config.flipIcons), durationTicks);
            applyTransform(label, BoardMath.wingText(scale, side, textX(), yBottom + (hasBar ? 0.44f : 0.4f), 0.02f, 0.4f), durationTicks);

            if (hasBar) {
                applyTransform(barBackground, BoardMath.wingBox(scale, side, textX() - 0.47f, yBottom + 0.09f, 0f, 0.94f, 0.04f, 0.012f), durationTicks);
                applyTransform(barFill, BoardMath.wingBox(scale, side, textX() - 0.47f, yBottom + 0.088f, 0f, 0.0001f, 0.044f, 0.018f), durationTicks);
            } else {
                applyTransform(barBackground, BoardMath.zero(), durationTicks);
                applyTransform(barFill, BoardMath.zero(), durationTicks);
            }

            updateText();
        }

        void fold() {
            for (Display part : parts) {
                Transformation target = targetTransforms.get(part);
                if (target != null) {
                    interpolate(part, BoardMath.flattenY(target), 3);
                }
            }
        }

        void updateText() {
            if (spec == null) {
                return;
            }

            Tab current = activeTab();
            String labelText = stats.format(applyTheme(config.tileLabelFormat, current).replace("{label}", spec.label()));
            setDisplayText(label, labelText);

            String valueText = stats.format(applyTheme(config.tileValueFormat, current).replace("{value}", spec.valueFor(stats.period())));
            boolean valueChanged = setDisplayText(value, valueText);

            boolean hasBar = spec.barPlaceholder() != null;
            if (valueChanged || lastValueScale < 0f) {
                float valueScale = BoardMath.fitTextScale(MINI_MESSAGE.stripTags(valueText), 0.95f, 0.8f);
                if (Math.abs(valueScale - lastValueScale) > 0.001f) {
                    lastValueScale = valueScale;
                    applyTransform(value, BoardMath.wingText(scale, side, textX(), yBottom + (hasBar ? 0.16f : 0.1f), 0.02f, valueScale), 0);
                }
            }

            if (hasBar) {
                double rawPercent = stats.parseNumber(spec.barPlaceholder());
                float fill = (float) Math.max(0.0, Math.min(1.0, rawPercent / 100.0));
                if (Math.abs(fill - lastFill) > 0.001f) {
                    lastFill = fill;
                    applyTransform(
                            barFill,
                            BoardMath.wingBox(scale, side, textX() - 0.47f, yBottom + 0.088f, 0f, Math.max(0.0001f, 0.94f * fill), 0.044f, 0.018f),
                            10
                    );
                }
            }
        }

        private float iconX() {
            return side < 0 ? xStart + 0.3f : xStart + TILE_WIDTH - 0.3f;
        }

        private float textX() {
            return side < 0 ? xStart + 1.0f : xStart + TILE_WIDTH - 1.0f;
        }
    }

    private final class TabView {
        final int index;
        final float x;
        final float z;
        final ItemDisplay icon;
        final TextDisplay label;
        boolean selected;
        boolean hovered;
        float spinAngle;

        TabView(int index, float x) {
            this.index = index;
            this.x = x;
            this.z = BoardMath.arcZ(x);

            this.icon = spawnItem();
            this.icon.setItemStack(new ItemStack(config.tabs.get(index).icon()));
            this.label = spawnText(x, 0.18f, z, 0.36f);

            revealGroups.put(icon, 4);
            revealGroups.put(label, 4);

            spawnButton(x, 0.15f, z + 0.1f, 0.5f, 0.8f, new ClickButton() {
                @Override
                void onClick() {
                    if (index != selectedTab) {
                        selectTab(index, true);
                    }
                }

                @Override
                void onHover(boolean isHovered) {
                    hovered = isHovered;
                    updateIconTransform(3);
                }
            });

            updateIconTransform(0);
        }

        void setSelected(boolean isSelected) {
            this.selected = isSelected;
            if (!isSelected) {
                spinAngle = 0f;
            }
            updateIconTransform(4);
            updateLabel();
        }

        void stepSpin() {
            if (!selected) {
                return;
            }
            spinAngle += (float) (Math.PI / 2.0);
            updateIconTransform(20);
        }

        void updateLabel() {
            String format = selected ? applyTheme(config.tabSelectedFormat, activeTab()) : config.tabFormat;
            String rendered = stats.format(format.replace("{label}", config.tabs.get(index).label()));
            setDisplayText(label, rendered);
        }

        private void updateIconTransform(int durationTicks) {
            float iconScale = selected ? TAB_SELECTED_SCALE : (hovered ? TAB_HOVER_SCALE : TAB_SCALE);
            float y = TAB_Y + (selected ? 0.12f : 0f);

            Quaternionf rotation = new Quaternionf().rotationY(spinAngle);
            if (config.flipIcons) {
                rotation.rotateY((float) Math.PI);
            }

            Transformation transform = new Transformation(
                    new Vector3f(x, y, z).mul(scale),
                    rotation,
                    new Vector3f(iconScale * scale),
                    new Quaternionf()
            );
            applyTransform(icon, transform, durationTicks);
        }
    }

    private abstract static class ClickButton {
        BoundingBox hitbox;
        boolean enabled = true;

        abstract void onClick();

        void onHover(boolean isHovered) {
        }
    }
}
