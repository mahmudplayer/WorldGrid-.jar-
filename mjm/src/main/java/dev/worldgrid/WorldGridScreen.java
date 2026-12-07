package dev.worldgrid;

import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.worldselection.CreateWorldScreen;
import net.minecraft.client.gui.screens.worldselection.EditWorldScreen;
import net.minecraft.client.gui.screens.worldselection.WorldOpenFlows;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.storage.LevelStorageSource;
import net.minecraft.world.level.storage.LevelSummary;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.InputStream;
import java.lang.reflect.Constructor;
import java.nio.charset.Charset;
import java.nio.charset.MalformedInputException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;
import java.util.zip.GZIPInputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

public class WorldGridScreen extends Screen {
    private static final int COLS = 3;
    private static final int GAP = 10;
    private static final int SLIDER_W = 8;
    private static final int TOP_BAR_H = 26;
    private static final Identifier PEN_TEX = Identifier.fromNamespaceAndPath("worldgrid", "textures/gui/pen.png");

    private record WorldMeta(boolean hardcore, long daysPlayed, long lastPlayedMs) {}

    private final Screen parent;
    private final List<LevelSummary> worlds = new ArrayList<>();
    private final Map<String, Identifier> tex = new HashMap<>();
    private final Set<String> missing = new HashSet<>();
    private final Map<String, WorldMeta> metaCache = new HashMap<>();
    private final AtomicInteger importProgressPercent = new AtomicInteger(0);

    private Button backBtn;
    private Button createBtn;
    private Button importBtn;
    private Button mpBtn;
    private Button realmsBtn;

    private int cardW;
    private int imgH;
    private int footerH;
    private int editPanelW;
    private int cardH;
    private int gridX;
    private int gridY;
    private int viewH;
    private int totalH;
    private double scroll;
    private boolean draggingSlider;
    private double sliderDragOffsetY;
    private boolean penChecked;
    private boolean penAvailable;
    private Component statusMessage = Component.empty();
    private volatile boolean importingZip = false;
    private volatile boolean extractingZip = false;
    private boolean dragOverActive = false;

    public WorldGridScreen(Screen parent) {
        super(Component.literal("PLAY"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        this.draggingSlider = false;
        int sideMargin = 28;

        this.backBtn = this.addRenderableWidget(Button.builder(Component.empty(), b -> this.onClose())
                .bounds(8, 3, 22, 20).build());

        int actionY = TOP_BAR_H + 8;
        int gap = 8;
        int btnCount = 4;
        int sliderReserve = GAP + SLIDER_W + 6;
        int usableW = Math.max(300, this.width - sideMargin * 2 - sliderReserve);

        int btnW = Math.max(76, (usableW - gap * (btnCount - 1)) / btnCount);
        int totalBtnW = btnW * btnCount + gap * (btnCount - 1);
        int btnStartX = sideMargin + Math.max(0, (usableW - totalBtnW) / 2);

        this.createBtn = this.addRenderableWidget(Button.builder(Component.empty(), b -> {
            if (this.minecraft != null) {
                CreateWorldScreen.openFresh(this.minecraft, () -> this.minecraft.setScreenAndShow(this));
            }
        }).bounds(btnStartX, actionY, btnW, 20).build());

        this.importBtn = this.addRenderableWidget(Button.builder(Component.empty(), b -> importLatestZipWorld())
                .bounds(btnStartX + (btnW + gap), actionY, btnW, 20).build());

        this.mpBtn = this.addRenderableWidget(Button.builder(Component.empty(), b -> openScreenByCandidates(
                "net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen",
                "net.minecraft.client.gui.screens.multiplayer.MultiplayerScreen"
        )).bounds(btnStartX + (btnW + gap) * 2, actionY, btnW, 20).build());

        this.realmsBtn = this.addRenderableWidget(Button.builder(Component.empty(), b -> openScreenByCandidates(
                "com.mojang.realmsclient.RealmsMainScreen",
                "net.minecraft.realms.RealmsScreen"
        )).bounds(btnStartX + (btnW + gap) * 3, actionY, btnW, 20).build());

        this.gridY = actionY + 28;
        int bottomMargin = 18;
        this.viewH = Math.max(100, this.height - this.gridY - bottomMargin);

        this.cardW = Math.max(150, (usableW - GAP * (COLS - 1)) / COLS);
        this.imgH = (this.cardW * 9) / 16;

        int lineH = (this.font != null) ? this.font.lineHeight : 9;
        this.footerH = Math.max(50, 4 + lineH + 3 + 13 + 3 + lineH + 5);
        this.editPanelW = Math.max(30, Math.min(44, this.footerH - 4));
        this.cardH = this.imgH + this.footerH;

        int usedW = this.cardW * COLS + GAP * (COLS - 1);
        this.gridX = sideMargin + Math.max(0, (usableW - usedW) / 2);

        recomputeTotalHeight();
        reload();
    }

    private void recomputeTotalHeight() {
        int rows = (this.worlds.size() + COLS - 1) / COLS;
        this.totalH = Math.max(0, rows * this.cardH + Math.max(0, rows - 1) * GAP);
        clampScroll();
    }

    private void openScreenByCandidates(String... classNames) {
        if (this.minecraft == null) return;
        for (String cn : classNames) {
            try {
                Class<?> clazz = Class.forName(cn);
                for (Constructor<?> ctor : clazz.getConstructors()) {
                    Class<?>[] params = ctor.getParameterTypes();
                    if (params.length == 1 && Screen.class.isAssignableFrom(params[0])) {
                        Object inst = ctor.newInstance(this);
                        if (inst instanceof Screen s) {
                            this.minecraft.setScreenAndShow(s);
                            return;
                        }
                    }
                }
                for (Constructor<?> ctor : clazz.getConstructors()) {
                    if (ctor.getParameterCount() == 0) {
                        Object inst = ctor.newInstance();
                        if (inst instanceof Screen s) {
                            this.minecraft.setScreenAndShow(s);
                            return;
                        }
                    }
                }
            } catch (Throwable ignored) {
            }
        }
        this.statusMessage = Component.literal("Menü açılamadı");
    }

    @Override
    public void onFilesDrop(List<Path> files) {
        this.dragOverActive = false;
        if (files == null || files.isEmpty() || this.importingZip) return;
        Path zipCandidate = files.stream()
                .filter(Files::isRegularFile)
                .filter(p -> p.getFileName().toString().toLowerCase().endsWith(".zip"))
                .findFirst()
                .orElse(null);
        if (zipCandidate != null) {
            importZipArchiveAsync(zipCandidate);
        } else {
            this.statusMessage = Component.literal("Lütfen bir .zip dünya arşivi sürükleyin");
        }
    }

    private Path openZipFileChooser(Path initialDir) {
        try {
            List<String> cmd = null;
            if (Files.isExecutable(Path.of("/usr/bin/kdialog"))) {
                cmd = List.of("/usr/bin/kdialog", "--getopenfilename",
                        initialDir != null ? initialDir.toString() : System.getProperty("user.home"),
                        "*.zip | ZIP World Archives (*.zip)");
            } else if (Files.isExecutable(Path.of("/usr/bin/zenity"))) {
                cmd = List.of("/usr/bin/zenity", "--file-selection",
                        "--file-filter=ZIP Archives | *.zip");
            }
            if (cmd != null) {
                Process proc = new ProcessBuilder(cmd).start();
                String out = new String(proc.getInputStream().readAllBytes(), StandardCharsets.UTF_8).trim();
                int code = proc.waitFor();
                if (code == 0 && !out.isBlank()) {
                    Path chosen = safePath(out);
                    if (chosen != null && Files.isRegularFile(chosen)) {
                        return chosen;
                    }
                }
                return null;
            }
        } catch (Throwable ignored) {
        }

        try {
            if (!java.awt.GraphicsEnvironment.isHeadless()) {
                java.awt.FileDialog fd = new java.awt.FileDialog((java.awt.Frame) null, "Select World (.zip)", java.awt.FileDialog.LOAD);
                if (initialDir != null && Files.isDirectory(initialDir)) {
                    fd.setDirectory(initialDir.toString());
                }
                fd.setFilenameFilter((dir, name) -> name != null && name.toLowerCase().endsWith(".zip"));
                fd.setVisible(true);
                if (fd.getFile() != null) {
                    Path chosen = safePath(fd.getDirectory(), fd.getFile());
                    if (chosen != null && Files.isRegularFile(chosen)) {
                        return chosen;
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private void importLatestZipWorld() {
        if (this.minecraft == null || this.minecraft.gameDirectory == null || this.importingZip) return;
        Path gameDir = this.minecraft.gameDirectory.toPath();
        this.importingZip = true;
        this.extractingZip = false;
        this.importProgressPercent.set(0);
        this.statusMessage = Component.literal("Dosya seçici açılıyor...");

        CompletableFuture
                .supplyAsync(() -> openZipFileChooser(gameDir))
                .thenAcceptAsync(picked -> {
                    if (this.minecraft == null) {
                        this.importingZip = false;
                        return;
                    }
                    if (picked == null) {
                        this.importingZip = false;
                        this.extractingZip = false;
                        this.importProgressPercent.set(0);
                        this.statusMessage = Component.literal("İçe aktarma iptal edildi");
                        return;
                    }
                    importZipArchiveAsync(picked);
                }, runnable -> {
                    if (this.minecraft != null) {
                        this.minecraft.execute(runnable);
                    }
                });
    }

    private void importZipArchiveAsync(Path zipFile) {
        if (this.minecraft == null || this.minecraft.gameDirectory == null || zipFile == null) {
            this.importingZip = false;
            this.extractingZip = false;
            return;
        }
        Path savesDir = this.minecraft.gameDirectory.toPath().resolve("saves");
        this.importingZip = true;
        this.extractingZip = true;
        this.importProgressPercent.set(5);
        this.statusMessage = Component.literal("İçe aktarılıyor: " + zipFile.getFileName());

        CompletableFuture.supplyAsync(() -> {
            try {
                Files.createDirectories(savesDir);
                String baseName = zipFile.getFileName().toString().replaceFirst("(?i)\\.zip$", "");
                String safeName = baseName.replaceAll("[^a-zA-Z0-9._\\- ]", "_").trim();
                if (safeName.isEmpty()) safeName = "ImportedWorld";

                Path targetDir = savesDir.resolve(safeName);
                int idx = 1;
                while (Files.exists(targetDir)) {
                    targetDir = savesDir.resolve(safeName + " (" + idx++ + ")");
                }
                Files.createDirectories(targetDir);
                this.importProgressPercent.set(15);

                extractZipSafeWithProgress(zipFile, targetDir);
                this.importProgressPercent.set(85);

                Path worldRoot = findLevelDatFolder(targetDir);
                if (worldRoot != null && !worldRoot.equals(targetDir)) {
                    moveContents(worldRoot, targetDir);
                }
                this.importProgressPercent.set(100);
                return targetDir.getFileName().toString();
            } catch (Exception ex) {
                throw new CompletionException(ex);
            }
        }).whenCompleteAsync((importedName, throwable) -> {
            this.importingZip = false;
            this.extractingZip = false;
            this.importProgressPercent.set(0);
            if (this.minecraft == null) return;

            if (throwable != null) {
                Throwable cause = throwable.getCause() != null ? throwable.getCause() : throwable;
                cause.printStackTrace();
                String errMsg = (cause.getMessage() != null && !cause.getMessage().isBlank())
                        ? cause.getMessage()
                        : cause.getClass().getSimpleName();
                this.statusMessage = Component.literal("Zip hatası [" + cause.getClass().getSimpleName() + "]: " + errMsg);
            } else {
                this.statusMessage = Component.literal("Aktarıldı: " + importedName);
                reload();
            }
        }, runnable -> {
            if (this.minecraft != null) {
                this.minecraft.execute(runnable);
            }
        });
    }

    private void extractZipSafeWithProgress(Path zipFile, Path destDir) throws Exception {
        Path normDest = destDir.toRealPath();
        long totalBytes = Math.max(1L, Files.size(zipFile));
        Charset[] charsets = new Charset[]{
                StandardCharsets.UTF_8,
                Charset.forName("CP437"),
                StandardCharsets.ISO_8859_1
        };

        Exception lastErr = null;
        for (int idx = 0; idx < charsets.length; idx++) {
            Charset cs = charsets[idx];
            if (idx > 0) {
                try (Stream<Path> walk = Files.walk(normDest)) {
                    walk.sorted(Comparator.reverseOrder())
                            .filter(path -> !path.equals(normDest))
                            .forEach(path -> {
                                try {
                                    Files.deleteIfExists(path);
                                } catch (Exception ignored) {
                                }
                            });
                }
            }
            try (ZipInputStream zis = new ZipInputStream(Files.newInputStream(zipFile), cs)) {
                ZipEntry entry;
                long processed = 0L;
                byte[] buf = new byte[8192];
                while ((entry = zis.getNextEntry()) != null) {
                    Path out = normDest.resolve(entry.getName()).normalize();
                    if (!out.startsWith(normDest)) {
                        zis.closeEntry();
                        continue;
                    }
                    if (entry.isDirectory()) {
                        Files.createDirectories(out);
                    } else {
                        if (out.getParent() != null) {
                            Files.createDirectories(out.getParent());
                        }
                        try (var outStream = Files.newOutputStream(out)) {
                            int r;
                            while ((r = zis.read(buf)) != -1) {
                                outStream.write(buf, 0, r);
                                processed += r;
                                int pct = 15 + (int) Math.min(70L, (processed * 70L) / totalBytes);
                                this.importProgressPercent.set(pct);
                            }
                        }
                    }
                    zis.closeEntry();
                }
                return;
            } catch (IllegalArgumentException | MalformedInputException ex) {
                lastErr = ex;
            }
        }
        if (lastErr != null) {
            throw lastErr;
        }
    }

    private static Path safePath(String first, String... more) {
        try {
            return Path.of(first, more);
        } catch (InvalidPathException ignored) {
            return null;
        }
    }

    private Path findLevelDatFolder(Path root) {
        if (Files.isRegularFile(root.resolve("level.dat"))) return root;
        try (Stream<Path> walk = Files.walk(root, 4)) {
            return walk.filter(Files::isRegularFile)
                    .filter(p -> p.getFileName().toString().equals("level.dat"))
                    .map(Path::getParent)
                    .findFirst()
                    .orElse(null);
        } catch (Exception ignored) {
            return null;
        }
    }

    private void moveContents(Path srcDir, Path dstDir) throws Exception {
        try (Stream<Path> list = Files.list(srcDir)) {
            for (Path p : list.toList()) {
                Path target = dstDir.resolve(p.getFileName().toString());
                if (!p.equals(target) && !Files.exists(target)) {
                    Files.move(p, target, StandardCopyOption.REPLACE_EXISTING);
                }
            }
        }
    }

    public void reload() {
        clearTextures();
        missing.clear();
        metaCache.clear();
        if (this.minecraft == null) return;
        LevelStorageSource src = this.minecraft.getLevelSource();
        try {
            LevelStorageSource.LevelCandidates candidates = src.findLevelCandidates();
            src.loadLevelSummaries(candidates).thenAcceptAsync(list -> {
                this.worlds.clear();
                this.worlds.addAll(list);
                recomputeTotalHeight();
            }, this.minecraft);
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    private double maxScroll() {
        return Math.max(0.0, this.totalH - this.viewH);
    }

    private void clampScroll() {
        double max = maxScroll();
        if (this.scroll < 0.0) this.scroll = 0.0;
        if (this.scroll > max) this.scroll = max;
    }

    private int sliderX() {
        return this.gridX + this.cardW * COLS + GAP * (COLS - 1) + GAP;
    }

    private int thumbHeight() {
        if (this.totalH <= this.viewH || this.totalH <= 0) return this.viewH;
        return Math.max(24, (int) Math.round((double) this.viewH * this.viewH / this.totalH));
    }

    private int thumbY() {
        double max = maxScroll();
        if (max <= 0.0) return this.gridY;
        int th = thumbHeight();
        int travel = Math.max(1, this.viewH - th);
        return this.gridY + (int) Math.round((this.scroll / max) * travel);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double dx, double dy) {
        if (my >= this.gridY && my <= this.gridY + this.viewH) {
            this.scroll -= dy * 36.0;
            clampScroll();
            return true;
        }
        return super.mouseScrolled(mx, my, dx, dy);
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent ev, double dx, double dy) {
        if (this.draggingSlider) {
            double max = maxScroll();
            int th = thumbHeight();
            int travel = Math.max(1, this.viewH - th);
            double desiredTop = ev.y() - this.sliderDragOffsetY;
            double ratio = (desiredTop - this.gridY) / travel;
            ratio = Math.max(0.0, Math.min(1.0, ratio));
            this.scroll = ratio * max;
            return true;
        }
        return super.mouseDragged(ev, dx, dy);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent ev) {
        this.draggingSlider = false;
        return super.mouseReleased(ev);
    }

    private int cardX(int col) {
        return this.gridX + col * (this.cardW + GAP);
    }

    private int cardY(int row) {
        return (int) Math.round(this.gridY + row * (this.cardH + GAP) - this.scroll);
    }

    private Path safeResolve(Path base, String child) {
        try {
            return base.resolve(child);
        } catch (InvalidPathException ignored) {
            return null;
        }
    }

    private Path resolveWorldFolder(String levelId) {
        if (this.minecraft == null || this.minecraft.gameDirectory == null || levelId == null) return null;
        Path savesDir = this.minecraft.gameDirectory.toPath().resolve("saves");
        if (!Files.isDirectory(savesDir)) return null;

        String cleanTarget = levelId.replaceAll("§.", "");
        Path direct = safeResolve(savesDir, levelId);
        if (direct != null && Files.isDirectory(direct)) return direct;

        Path cleaned = safeResolve(savesDir, cleanTarget);
        if (cleaned != null && Files.isDirectory(cleaned)) return cleaned;

        try (Stream<Path> stream = Files.list(savesDir)) {
            return stream.filter(Files::isDirectory)
                    .filter(p -> {
                        String name = p.getFileName().toString();
                        return name.equals(levelId) || name.replaceAll("§.", "").equals(cleanTarget);
                    })
                    .findFirst()
                    .orElse(null);
        } catch (Exception ignored) {
            return null;
        }
    }

    private Path resolveThumbnailPath(String levelId) {
        Path dir = resolveWorldFolder(levelId);
        if (dir == null) return null;
        Path thumb = dir.resolve("thumbnail.png");
        return Files.isRegularFile(thumb) ? thumb : null;
    }

    private WorldMeta getWorldMeta(LevelSummary summary) {
        String id = summary.getLevelId();
        WorldMeta cached = this.metaCache.get(id);
        if (cached != null) return cached;

        boolean hc = false;
        try {
            var m = summary.getClass().getMethod("isHardcore");
            Object res = m.invoke(summary);
            if (res instanceof Boolean b) hc = b;
        } catch (Exception ignored) {
        }

        long lastPlayed = 0L;
        try {
            var lp = summary.getClass().getMethod("getLastPlayed");
            Object r = lp.invoke(summary);
            if (r instanceof Long l) lastPlayed = l;
        } catch (Exception ignored) {
        }

        long ticks = 0L;
        boolean foundClockTicks = false;

        Path folder = resolveWorldFolder(id);
        if (folder != null) {
            Path clockDat = folder.resolve("data").resolve("minecraft").resolve("world_clocks.dat");
            if (Files.isRegularFile(clockDat)) {
                Long clockTicks = readOverworldClockTicks(clockDat);
                if (clockTicks != null && clockTicks >= 0L) {
                    ticks = clockTicks;
                    foundClockTicks = true;
                }
            }

            Path levelDat = folder.resolve("level.dat");
            if (Files.isRegularFile(levelDat)) {
                ParsedDat parsed = readLevelDat(levelDat);
                if (parsed.hasHardcore) hc = parsed.hardcore;
                if (!foundClockTicks && parsed.hasDayTime) {
                    ticks = parsed.dayTime;
                }
                if (parsed.lastPlayed > 0L) lastPlayed = parsed.lastPlayed;
            }
            if (lastPlayed <= 0L) {
                try {
                    lastPlayed = Files.getLastModifiedTime(levelDat).toMillis();
                } catch (Exception ignored) {
                }
            }
        }

        long days = Math.max(0L, ticks / 24000L);
        WorldMeta meta = new WorldMeta(hc, days, lastPlayed);
        this.metaCache.put(id, meta);
        return meta;
    }

    private static Long readOverworldClockTicks(Path clockPath) {
        try (InputStream raw = Files.newInputStream(clockPath);
             GZIPInputStream gzip = new GZIPInputStream(raw)) {
            DataInputStream in = new DataInputStream(new ByteArrayInputStream(gzip.readAllBytes()));
            int rootType = in.readUnsignedByte();
            if (rootType != 10) return null;
            readUtf(in);

            Long[] result = new Long[1];
            parseClockCompound(in, "", result);
            return result[0];
        } catch (Exception ignored) {
            return null;
        }
    }

    private static void parseClockCompound(DataInputStream in, String prefix, Long[] out) throws Exception {
        while (in.available() > 0) {
            int tagType = in.readUnsignedByte();
            if (tagType == 0) return;
            String name = readUtf(in);
            String fullPath = prefix.isEmpty() ? name : (prefix + "." + name);
            readClockPayload(in, tagType, fullPath, out);
        }
    }

    private static void readClockPayload(DataInputStream in, int tagType, String fullPath, Long[] out) throws Exception {
        switch (tagType) {
            case 1 -> skipExact(in, 1);
            case 2 -> skipExact(in, 2);
            case 3 -> skipExact(in, 4);
            case 4 -> {
                long v = in.readLong();
                if ("data.minecraft:overworld.total_ticks".equals(fullPath)) {
                    out[0] = v;
                }
            }
            case 5 -> skipExact(in, 4);
            case 6 -> skipExact(in, 8);
            case 7 -> skipExact(in, Math.max(0, in.readInt()));
            case 8 -> skipExact(in, in.readUnsignedShort());
            case 9 -> {
                int elemType = in.readUnsignedByte();
                int len = Math.max(0, in.readInt());
                for (int i = 0; i < len; i++) {
                    readClockPayload(in, elemType, fullPath + "[]", out);
                }
            }
            case 10 -> parseClockCompound(in, fullPath, out);
            case 11 -> skipExact(in, Math.max(0, in.readInt()) * 4);
            case 12 -> skipExact(in, Math.max(0, in.readInt()) * 8);
            default -> throw new IllegalStateException("Unknown NBT tag type: " + tagType);
        }
    }

    private record ParsedDat(boolean hasHardcore, boolean hardcore, boolean hasDayTime, long dayTime, long lastPlayed) {}

    private static ParsedDat readLevelDat(Path path) {
        try {
            Class<?> nbtIo = Class.forName("net.minecraft.nbt.NbtIo");
            Object root = null;
            try {
                Class<?> accClass = Class.forName("net.minecraft.nbt.NbtAccounter");
                Object acc = accClass.getMethod("unlimitedHeap").invoke(null);
                root = nbtIo.getMethod("readCompressed", Path.class, accClass).invoke(null, path, acc);
            } catch (Throwable ignored) {
            }
            if (root == null) {
                try (InputStream raw = Files.newInputStream(path)) {
                    root = nbtIo.getMethod("readCompressed", InputStream.class).invoke(null, raw);
                } catch (Throwable ignored) {
                }
            }
            if (root == null) return new ParsedDat(false, false, false, 0L, 0L);

            Object data = invokeTag(root, "getCompoundOrEmpty", "Data");
            if (data == null) data = invokeTag(root, "getCompound", "Data");
            if (data == null) data = root;

            Boolean hc = readTagBoolean(data, "hardcore");
            Long time = readTagLong(data, "Time");
            Long lastPlayed = readTagLong(data, "LastPlayed");

            return new ParsedDat(
                    hc != null,
                    hc != null && hc,
                    time != null,
                    time != null ? time : 0L,
                    lastPlayed != null ? lastPlayed : 0L
            );
        } catch (Throwable ignored) {
            return new ParsedDat(false, false, false, 0L, 0L);
        }
    }

    private static void skipExact(DataInputStream in, int bytes) throws Exception {
        if (bytes > 0) {
            in.readFully(new byte[bytes]);
        }
    }

    private static String readUtf(DataInputStream in) throws Exception {
        int len = in.readUnsignedShort();
        byte[] buf = new byte[len];
        in.readFully(buf);
        return new String(buf, StandardCharsets.UTF_8);
    }

    private static Object invokeTag(Object tag, String method, String key) {
        try {
            return tag.getClass().getMethod(method, String.class).invoke(tag, key);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static Boolean readTagBoolean(Object tag, String key) {
        Object opt = invokeTag(tag, "getBoolean", key);
        if (opt instanceof Boolean b) return b;
        if (opt instanceof java.util.Optional<?> o && o.isPresent() && o.get() instanceof Boolean b) return b;
        Object bVal = invokeTag(tag, "getByte", key);
        if (bVal instanceof Byte b) return b != 0;
        if (bVal instanceof java.util.Optional<?> o && o.isPresent() && o.get() instanceof Byte b) return b != 0;
        return null;
    }

    private static Long readTagLong(Object tag, String key) {
        for (String mName : new String[]{"getLong", "getInt"}) {
            Object opt = invokeTag(tag, mName, key);
            if (opt instanceof Long l) return l;
            if (opt instanceof Integer i) return i.longValue();
            if (opt instanceof java.util.Optional<?> o && o.isPresent()) {
                Object inner = o.get();
                if (inner instanceof Long l) return l;
                if (inner instanceof Integer i) return i.longValue();
            }
        }
        return null;
    }

    private String formatDateYmd(long epochMs) {
        long ts = epochMs > 0L ? epochMs : System.currentTimeMillis();
        LocalDate d = Instant.ofEpochMilli(ts).atZone(ZoneId.systemDefault()).toLocalDate();
        return d.getYear() + "/" + d.getMonthValue() + "/" + d.getDayOfMonth();
    }

    private String resolveModeText(LevelSummary summary, boolean hardcore) {
        if (hardcore) return "Hardcore";
        for (String mName : new String[]{"gameMode", "getGameMode"}) {
            try {
                var method = summary.getClass().getMethod(mName);
                Object gm = method.invoke(summary);
                if (gm != null) {
                    var nameMethod = gm.getClass().getMethod("getShortDisplayName");
                    Object comp = nameMethod.invoke(gm);
                    if (comp instanceof Component c) return c.getString();
                }
            } catch (Exception ignored) {
            }
        }
        return "";
    }

    private Identifier texture(LevelSummary summary) {
        String id = summary.getLevelId();
        if (this.tex.containsKey(id)) return this.tex.get(id);
        if (this.missing.contains(id)) return null;

        Path thumb = resolveThumbnailPath(id);
        if (thumb == null) {
            this.missing.add(id);
            return null;
        }

        try (InputStream in = Files.newInputStream(thumb)) {
            NativeImage img = NativeImage.read(in);
            Identifier rl = Identifier.fromNamespaceAndPath("worldgrid", "thumb/" + Integer.toHexString(id.hashCode()));
            DynamicTexture dt = new DynamicTexture(() -> "worldgrid_thumb", img);
            Objects.requireNonNull(this.minecraft).getTextureManager().register(rl, dt);
            this.tex.put(id, rl);
            return rl;
        } catch (Exception e) {
            this.missing.add(id);
            return null;
        }
    }

    private boolean isPenTextureReady() {
        if (this.penChecked) return this.penAvailable;
        this.penChecked = true;
        if (this.minecraft == null || this.minecraft.getResourceManager() == null) {
            this.penAvailable = false;
            return false;
        }
        this.penAvailable = this.minecraft.getResourceManager().getResource(PEN_TEX).isPresent();
        return this.penAvailable;
    }

    private void drawPenIcon(GuiGraphicsExtractor g, int boxX, int boxY, int boxW, int boxH) {
        if (!isPenTextureReady()) return;
        int iconSize = Math.min(16, Math.min(boxW - 6, boxH - 6));
        if (iconSize < 8) return;
        int ix = boxX + (boxW - iconSize) / 2;
        int iy = boxY + (boxH - iconSize) / 2;
        g.blit(RenderPipelines.GUI_TEXTURED, PEN_TEX, ix, iy, 0.0F, 0.0F, iconSize, iconSize, iconSize, iconSize);
    }

    private void drawHardcoreHeart(GuiGraphicsExtractor g, int hx, int hy) {
        g.fill(hx + 1, hy + 1, hx + 4, hy + 2, 0xFFFF2B2B);
        g.fill(hx + 5, hy + 1, hx + 8, hy + 2, 0xFFFF2B2B);
        g.fill(hx, hy + 2, hx + 9, hy + 5, 0xFFE01E1E);
        g.fill(hx + 1, hy + 5, hx + 8, hy + 6, 0xFFC81414);
        g.fill(hx + 2, hy + 6, hx + 7, hy + 7, 0xFFA80E0E);
        g.fill(hx + 3, hy + 7, hx + 6, hy + 8, 0xFF880808);
        g.fill(hx + 4, hy + 8, hx + 5, hy + 9, 0xFF660404);
        g.fill(hx + 2, hy + 2, hx + 3, hy + 3, 0xFFFF9A9A);
    }

    private void drawCardDepthFrame(GuiGraphicsExtractor g, int x, int y, int w, int h, boolean hover, boolean hardcore) {
        g.fill(x + 2, y + 3, x + w + 2, y + h + 3, 0x66000000);
        g.fill(x, y, x + w, y + h, 0xFF2B2B2B);
        int borderColor = hardcore ? (hover ? 0xFFFF5555 : 0xFFD62828) : (hover ? 0xFF8A8A8A : 0xFF141414);
        g.fill(x, y, x + w, y + 1, borderColor);
        g.fill(x, y + h - 1, x + w, y + h, borderColor);
        g.fill(x, y, x + 1, y + h, borderColor);
        g.fill(x + w - 1, y, x + w, y + h, borderColor);
        if (!hardcore) {
            g.fill(x + 1, y + 1, x + w - 1, y + 2, 0x44FFFFFF);
        } else {
            g.fill(x + 1, y + 1, x + w - 1, y + 2, 0x66FF4444);
            g.fill(x + 1, y + 1, x + 2, y + h - 1, 0x66FF4444);
            g.fill(x + w - 2, y + 1, x + w - 1, y + h - 1, 0x66FF4444);
        }
    }

    private void drawBedrockButton(GuiGraphicsExtractor g, Button btn, String text, int mx, int my, boolean greenAccent) {
        if (btn == null || !btn.visible) return;
        int x = btn.getX();
        int y = btn.getY();
        int w = btn.getWidth();
        int h = btn.getHeight();
        boolean hover = btn.active && mx >= x && mx < x + w && my >= y && my < y + h;

        int baseFace;
        int topBevel;
        int botBevel;
        int border;
        int textColor;

        if (greenAccent) {
            baseFace  = hover ? 0xFF479C4A : 0xFF38823B;
            topBevel  = hover ? 0xFF75C978 : 0xFF59AC5C;
            botBevel  = hover ? 0xFF225724 : 0xFF1A451C;
            border    = hover ? 0xFFFFFFFF : 0xFF102611;
            textColor = 0xFFFFFFFF;
        } else {
            baseFace  = hover ? 0xFFDADADA : 0xFFC6C6C6;
            topBevel  = hover ? 0xFFF7F7F7 : 0xFFE8E8E8;
            botBevel  = hover ? 0xFF767676 : 0xFF646464;
            border    = hover ? 0xFFFFFFFF : 0xFF141414;
            textColor = hover ? 0xFFFFFF55 : 0xFF1E1E1E;
        }

        g.fill(x + 1, y + 2, x + w + 1, y + h + 2, 0x55000000);
        g.fill(x, y, x + w, y + h, baseFace);
        g.fill(x + 1, y + 1, x + w - 1, y + 2, topBevel);
        g.fill(x + 1, y + 1, x + 2, y + h - 1, topBevel);
        g.fill(x + 1, y + h - 2, x + w - 1, y + h - 1, botBevel);
        g.fill(x + w - 2, y + 1, x + w - 1, y + h - 1, botBevel);
        g.fill(x, y, x + w, y + 1, border);
        g.fill(x, y + h - 1, x + w, y + h, border);
        g.fill(x, y, x + 1, y + h, border);
        g.fill(x + w - 1, y, x + w, y + h, border);

        String clipped = this.font.plainSubstrByWidth(text, Math.max(12, w - 8));
        int ty = y + (h - this.font.lineHeight) / 2 + 1;
        ShadowlessText.drawCentered(g, this.font, clipped, x + w / 2, ty, textColor);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float pt) {
        super.extractRenderState(g, mx, my, pt);
        g.fill(0, 0, this.width, this.height, 0x61000000);

        g.fill(0, 0, this.width, TOP_BAR_H, 0xFFE6E6E6);
        g.fill(0, TOP_BAR_H - 2, this.width, TOP_BAR_H, 0xFF9E9E9E);
        g.fill(0, TOP_BAR_H, this.width, TOP_BAR_H + 1, 0xFF181818);
        ShadowlessText.drawCentered(g, this.font, "PLAY", this.width / 2, 9, 0xFF1E1E1E);

        if (!this.statusMessage.getString().isEmpty()) {
            String st = this.font.plainSubstrByWidth(this.statusMessage.getString(), 180);
            ShadowlessText.drawLeft(g, this.font, st, this.width - this.font.width(st) - 14, 9, 0xFF333333);
        }

        if (this.backBtn != null) {
            boolean bHover = mx >= this.backBtn.getX() && mx < this.backBtn.getX() + this.backBtn.getWidth()
                    && my >= this.backBtn.getY() && my < this.backBtn.getY() + this.backBtn.getHeight();
            if (bHover) {
                g.fill(this.backBtn.getX(), this.backBtn.getY(),
                        this.backBtn.getX() + this.backBtn.getWidth(),
                        this.backBtn.getY() + this.backBtn.getHeight(), 0xFFD0D0D0);
            }
            ShadowlessText.drawCentered(g, this.font, "<",
                    this.backBtn.getX() + this.backBtn.getWidth() / 2,
                    this.backBtn.getY() + (this.backBtn.getHeight() - this.font.lineHeight) / 2 + 1,
                    0xFF1E1E1E);
        }

        drawBedrockButton(g, this.createBtn, Component.translatable("selectWorld.create").getString(), mx, my, true);

        int pct = this.importProgressPercent.get();
        String importLabel = this.extractingZip ? (pct + "%") : "Import (.zip)";
        drawBedrockButton(g, this.importBtn, importLabel, mx, my, false);
        if (this.extractingZip && this.importBtn != null && this.importBtn.visible) {
            int bx = this.importBtn.getX();
            int by = this.importBtn.getY();
            int bw = this.importBtn.getWidth();
            int bh = this.importBtn.getHeight();
            int fillW = Math.max(0, Math.min(bw - 2, ((bw - 2) * pct) / 100));
            g.fill(bx + 1, by + 1, bx + 1 + fillW, by + bh - 1, 0xFF4CAF50);
            String pctText = pct + "%";
            int ty = by + (bh - this.font.lineHeight) / 2 + 1;
            ShadowlessText.drawCentered(g, this.font, pctText, bx + bw / 2, ty, 0xFFFFFFFF);
        }

        drawBedrockButton(g, this.mpBtn, "Çok Oyunculu", mx, my, false);
        drawBedrockButton(g, this.realmsBtn, "Realms", mx, my, false);

        int top = this.gridY;
        int bottom = this.gridY + this.viewH;
        int gridRight = this.gridX + this.cardW * COLS + GAP * (COLS - 1);

        g.enableScissor(this.gridX - 2, top - 2, gridRight + 4, bottom + 4);

        for (int i = 0; i < this.worlds.size(); i++) {
            int row = i / COLS;
            int col = i % COLS;
            int x = cardX(col);
            int y = cardY(row);

            if (y + this.cardH + 4 < top || y - 2 > bottom) continue;

            LevelSummary s = this.worlds.get(i);
            WorldMeta meta = getWorldMeta(s);
            boolean hardcore = meta.hardcore;

            int footerTop = y + this.imgH;
            int editLeft = x + this.cardW - this.editPanelW - 1;
            int editBoxW = Math.max(1, (x + this.cardW - 1) - (editLeft + 1));
            int editBoxH = Math.max(1, (y + this.cardH - 1) - footerTop);

            boolean editHover = mx >= editLeft && mx <= x + this.cardW - 1 && my >= footerTop && my <= y + this.cardH - 1;
            boolean playHover = !editHover && mx >= x && mx <= x + this.cardW && my >= y && my <= y + this.cardH;

            drawCardDepthFrame(g, x, y, this.cardW, this.cardH, playHover || editHover, hardcore);

            int pad = 2;
            int innerW = Math.max(16, this.cardW - pad * 2);
            int maxThumbH = Math.max(12, this.imgH - pad);
            int fitW = innerW;
            int fitH = (fitW * 9) / 16;
            if (fitH > maxThumbH) {
                fitH = maxThumbH;
                fitW = (fitH * 16) / 9;
            }
            int thumbX = x + pad + (innerW - fitW) / 2;
            int thumbY = y + pad + (maxThumbH - fitH) / 2;

            g.fill(x + pad, y + pad, x + pad + innerW, y + pad + maxThumbH, 0xFF1A1A1A);
            Identifier rl = texture(s);
            if (rl != null) {
                g.blit(RenderPipelines.GUI_TEXTURED, rl, thumbX, thumbY, 0.0F, 0.0F, fitW, fitH, fitW, fitH);
            } else {
                g.fill(thumbX, thumbY, thumbX + fitW, thumbY + fitH, 0xFF3A3A3A);
            }

            if (playHover && my <= y + this.imgH) {
                g.fill(thumbX, thumbY, thumbX + fitW, thumbY + fitH, 0x1EFFFFFF);
            }

            if (hardcore) {
                String hcLabel = "Hardcore (" + meta.daysPlayed + " days)";
                int tagW = Math.min(fitW - 8, this.font.width(hcLabel) + 8);
                int tagH = 13;
                int tagX = thumbX + 3;
                int tagY = thumbY + fitH - tagH - 3;
                g.fill(tagX, tagY, tagX + tagW, tagY + tagH, 0xFFE57373);
                g.fill(tagX, tagY, tagX + tagW, tagY + 1, 0xFFFFCDD2);
                g.fill(tagX, tagY + tagH - 1, tagX + tagW, tagY + tagH, 0xFF3A1010);
                String clippedHc = this.font.plainSubstrByWidth(hcLabel, Math.max(10, tagW - 6));
                ShadowlessText.drawLeft(g, this.font, clippedHc, tagX + 3, tagY + 2, 0xFF141414);

                drawHardcoreHeart(g, thumbX + fitW - 13, thumbY + 4);
            }

            g.fill(x + 1, footerTop, x + this.cardW - 1, y + this.cardH - 1, playHover ? 0xFF353535 : 0xFF2D2D2D);
            g.fill(editLeft, footerTop, editLeft + 1, y + this.cardH - 1, 0xFF181818);
            g.fill(editLeft + 1, footerTop, x + this.cardW - 1, y + this.cardH - 1, editHover ? 0xFF4A4A4A : 0xFF343434);
            drawPenIcon(g, editLeft + 1, footerTop, editBoxW, editBoxH);

            int textAreaW = Math.max(24, editLeft - (x + 8) - 4);
            String rawTitle = s.getLevelName() != null ? s.getLevelName().replaceAll("§.", "") : "";
            String titleText = this.font.plainSubstrByWidth(rawTitle, textAreaW);
            int nameY = footerTop + 4;
            ShadowlessText.drawLeft(g, this.font, titleText, x + 7, nameY, 0xFFFFFFFF);

            String modeText = resolveModeText(s, hardcore);
            int badgeH = 12;
            int modeY = nameY + this.font.lineHeight + 3;
            if (!modeText.isEmpty()) {
                String clippedMode = this.font.plainSubstrByWidth(modeText, Math.max(16, textAreaW - 10));
                int badgeW = Math.min(textAreaW, this.font.width(clippedMode) + 6);
                g.fill(x + 7, modeY, x + 7 + badgeW, modeY + badgeH, hardcore ? 0xFF4A1919 : 0xFF1C1C1C);
                g.fill(x + 7, modeY, x + 7 + badgeW, modeY + 1, hardcore ? 0xFFFF6666 : 0xFF474747);
                ShadowlessText.drawLeft(g, this.font, clippedMode, x + 10, modeY + 2, hardcore ? 0xFFFFB4B4 : 0xFFE8E8E8);
            }

            String dateStr = formatDateYmd(meta.lastPlayedMs);
            int dateY = modeY + badgeH + 3;
            if (dateY + this.font.lineHeight <= y + this.cardH - 2) {
                String clippedDate = this.font.plainSubstrByWidth(dateStr, textAreaW);
                ShadowlessText.drawLeft(g, this.font, clippedDate, x + 7, dateY, 0xFFCCCCCC);
            }
        }

        g.disableScissor();

        if (this.dragOverActive) {
            g.fill(0, 0, this.width, this.height, 0x5522C55E);
            int cx = this.width / 2;
            int cy = this.height / 2;
            int arm = 22;
            int thick = 5;
            g.fill(cx - arm, cy - thick / 2, cx + arm, cy + (thick + 1) / 2, 0xFFFFFFFF);
            g.fill(cx - thick / 2, cy - arm, cx + (thick + 1) / 2, cy + arm, 0xFFFFFFFF);
        }

        if (!this.importingZip && this.importBtn != null && this.importBtn.visible) {
            int bx = this.importBtn.getX();
            int by = this.importBtn.getY();
            int bw = this.importBtn.getWidth();
            int bh = this.importBtn.getHeight();
            if (mx >= bx && mx < bx + bw && my >= by && my < by + bh) {
                String tip = "drag here an world.zip archive to import";
                int tw = this.font.width(tip) + 10;
                int th = this.font.lineHeight + 6;
                int tx = Math.max(4, Math.min(this.width - tw - 4, mx + 8));
                int tyTip = Math.max(4, Math.min(this.height - th - 4, my + 12));
                g.fill(tx, tyTip, tx + tw, tyTip + th, 0xF0181818);
                g.fill(tx, tyTip, tx + tw, tyTip + 1, 0xFF666666);
                g.fill(tx, tyTip + th - 1, tx + tw, tyTip + th, 0xFF666666);
                g.fill(tx, tyTip, tx + 1, tyTip + th, 0xFF666666);
                g.fill(tx + tw - 1, tyTip, tx + tw, tyTip + th, 0xFF666666);
                ShadowlessText.drawLeft(g, this.font, tip, tx + 5, tyTip + 3, 0xFFFFFFFF);
            }
        }

        int sx = sliderX();
        g.fill(sx, top, sx + SLIDER_W, bottom, 0x77161616);
        g.fill(sx, top, sx + 1, bottom, 0xFF101010);
        int th = thumbHeight();
        int ty = thumbY();
        boolean sliderHover = mx >= sx && mx <= sx + SLIDER_W && my >= ty && my <= ty + th;
        g.fill(sx, ty, sx + SLIDER_W, ty + th, (this.draggingSlider || sliderHover) ? 0xFFE5E5E5 : 0xFFA2A2A2);
        g.fill(sx, ty, sx + SLIDER_W, ty + 1, 0x88FFFFFF);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent ev, boolean dbl) {
        if (super.mouseClicked(ev, dbl)) return true;
        double mx = ev.x();
        double my = ev.y();

        int sx = sliderX();
        int th = thumbHeight();
        int ty = thumbY();
        if (mx >= sx - 2 && mx <= sx + SLIDER_W + 2 && my >= this.gridY && my <= this.gridY + this.viewH) {
            if (my >= ty && my <= ty + th) {
                this.draggingSlider = true;
                this.sliderDragOffsetY = my - ty;
            } else {
                double max = maxScroll();
                int travel = Math.max(1, this.viewH - th);
                double centeredTop = Math.max(this.gridY, Math.min(this.gridY + travel, my - th / 2.0));
                this.scroll = ((centeredTop - this.gridY) / travel) * max;
            }
            return true;
        }

        if (my < this.gridY || my > this.gridY + this.viewH) return false;

        int footerTopOffset = this.imgH;
        for (int i = 0; i < this.worlds.size(); i++) {
            int row = i / COLS;
            int col = i % COLS;
            int x = cardX(col);
            int y = cardY(row);

            if (mx >= x && mx <= x + this.cardW && my >= y && my <= y + this.cardH) {
                int editLeft = x + this.cardW - this.editPanelW - 1;
                if (my >= y + footerTopOffset && mx >= editLeft) {
                    edit(this.worlds.get(i));
                } else {
                    play(this.worlds.get(i));
                }
                return true;
            }
        }
        return false;
    }

    private void play(LevelSummary summary) {
        if (this.minecraft == null || summary.isLocked()) return;
        WorldOpenFlows flows = this.minecraft.createWorldOpenFlows();
        flows.openWorld(summary.getLevelId(), () -> this.minecraft.setScreenAndShow(this));
    }

    private void edit(LevelSummary summary) {
        if (this.minecraft == null) return;
        try {
            LevelStorageSource.LevelStorageAccess access = this.minecraft.getLevelSource().validateAndCreateAccess(summary.getLevelId());
            this.minecraft.setScreenAndShow(EditWorldScreen.create(this.minecraft, access, saved -> {
                try {
                    access.close();
                } catch (Exception ignored) {
                }
                this.minecraft.setScreenAndShow(this);
            }));
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    private void clearTextures() {
        if (this.minecraft != null) {
            this.tex.values().forEach(id -> this.minecraft.getTextureManager().release(id));
        }
        this.tex.clear();
    }

    @Override
    public void removed() {
        clearTextures();
        super.removed();
    }

    @Override
    public void onClose() {
        if (this.minecraft != null) {
            this.minecraft.setScreenAndShow(this.parent);
        }
    }
}
