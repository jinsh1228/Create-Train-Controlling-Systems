package net.createtraincontrol.lcd.client.web;

import net.createtraincontrol.screen.client.ScreenCache;
import net.createtraincontrol.screen.client.DevScreens;

import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.createtraincontrol.lcd.design.DesignLibrary;
import net.createtraincontrol.lcd.design.DesignTransfer;
import net.createtraincontrol.screen.ScreenDocument;
import net.createtraincontrol.lcd.network.DesignPayloads;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

public final class ServerScreens {
    private final Consumer<CustomPacketPayload> send;
    private Map<String, DesignPayloads.Info> catalog = Map.of();
    private final Map<String, DevScreens.Page> pages = new LinkedHashMap<>(16, 0.75f, true);
    private final Set<String> queue = new LinkedHashSet<>();
    private final Set<String> failed = new HashSet<>();
    private Download download;
    private ScreenDocument upload;
    private Consumer<DesignPayloads.Ack> finished;
    private int request;
    private int nextRequest;
    private int sent;
    private long deadline;

    private static final class Download {
        final int request;
        final DesignPayloads.Info info;
        final DesignTransfer transfer;
        long touched = System.nanoTime();

        Download(int request, DesignPayloads.Info info) {
            this.request = request;
            this.info = info;
            transfer = new DesignTransfer(info.size(), info.hash());
        }
    }

    public ServerScreens(Consumer<CustomPacketPayload> send) {
        this.send = send;
    }

    public List<DesignPayloads.Info> list() { return List.copyOf(catalog.values()); }
    public DesignPayloads.Info info(String id) { return id == null ? null : catalog.get(id); }
    public boolean busy() { return finished != null; }
    public int progress() { return upload == null ? 0 : (int) ((long) sent * 100 / upload.size()); }

    private int nextRequest() {
        if (++nextRequest == 0) nextRequest++;
        return nextRequest;
    }

    public void catalog(DesignPayloads.Catalog payload) {
        Map<String, DesignPayloads.Info> updated = new LinkedHashMap<>();
        long total = 0;
        for (var info : payload.designs()) {
            try {
                if (!info.id().equals(DesignLibrary.id(info.owner(), info.source())) || info.size() <= 0
                        || info.size() > ScreenDocument.MAX_BYTES || !info.hash().matches("[0-9a-f]{64}")) return;
            } catch (IllegalArgumentException exception) {
                return;
            }
            total += info.size();
            if (total > DesignLibrary.MAX_TOTAL_BYTES || updated.put(info.id(), info) != null) return;
        }
        catalog = updated;
        pages.entrySet().removeIf(entry -> !catalog.containsKey(entry.getKey())
                || !catalog.get(entry.getKey()).hash().equals(entry.getValue().revision()));
        queue.retainAll(catalog.keySet());
        failed.clear();
        if (download != null && !download.info.equals(catalog.get(download.info.id()))) download = null;
    }

    public DevScreens.Page get(String id) {
        var page = pages.get(id);
        if (page == null && catalog.containsKey(id) && !failed.contains(id) && queue.size() < ScreenCache.MAX_SCREENS
                && (download == null || !download.info.id().equals(id))) queue.add(id);
        return page;
    }

    public String error(String id) {
        return !catalog.containsKey(id) ? "Server design not found" : failed.contains(id)
                ? "Server design download failed; press F3 + T to retry" : "Downloading server design...";
    }

    public void upload(String source, String target, String expected, ScreenDocument document, Consumer<DesignPayloads.Ack> finished) {
        start(document, finished);
        send.accept(new DesignPayloads.Begin(request, target, source, expected, document.size(), document.hash()));
    }

    public void delete(DesignPayloads.Info info, Consumer<DesignPayloads.Ack> finished) {
        start(null, finished);
        send.accept(new DesignPayloads.Delete(request, info.id(), info.hash()));
    }

    private void start(ScreenDocument document, Consumer<DesignPayloads.Ack> finished) {
        upload = document;
        this.finished = finished;
        request = nextRequest();
        sent = 0;
        deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(35);
    }

    public void ack(DesignPayloads.Ack ack) {
        if (!busy() || ack.request() != request) return;
        deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(35);
        if (ack.error().isEmpty() && upload != null && (ack.offset() != sent
                || (ack.offset() == upload.size() && !DesignLibrary.isServerId(ack.id())))) {
            ack(new DesignPayloads.Ack(request, -1, "", "create_train_controlling_systems.lcd.designs.transfer_failed"));
            return;
        }
        if (!ack.error().isEmpty() || upload == null || ack.offset() == upload.size()) {
            var callback = finished;
            finished = null;
            upload = null;
            callback.accept(ack);
            return;
        }
        byte[] bytes = upload.chunk(sent);
        int offset = sent;
        sent += bytes.length;
        send.accept(new DesignPayloads.Chunk(request, offset, bytes));
    }

    public void data(DesignPayloads.Data data) {
        if (download == null || download.request != data.request() || !download.info.id().equals(data.id())) return;
        try {
            if (!download.info.hash().equals(data.hash()) || download.info.size() != data.size()) {
                throw new IllegalArgumentException("Changed download");
            }
            download.transfer.append(data.offset(), data.bytes());
            download.touched = System.nanoTime();
            if (download.transfer.complete()) {
                var document = download.transfer.finish();
                if (pages.size() >= ScreenCache.MAX_SCREENS) pages.remove(pages.keySet().iterator().next());
                pages.put(data.id(), new DevScreens.Page(document.html(), document.hash()));
                download = null;
            } else {
                send.accept(new DesignPayloads.Fetch(download.request, data.id(), data.hash(), download.transfer.offset()));
            }
        } catch (IllegalArgumentException exception) {
            failed.add(data.id());
            download = null;
        }
    }

    public void tick() {
        long now = System.nanoTime();
        if (busy() && now > deadline) ack(new DesignPayloads.Ack(request, -1, "", "create_train_controlling_systems.lcd.designs.timeout"));
        if (download != null && now - download.touched > TimeUnit.SECONDS.toNanos(35)) {
            failed.add(download.info.id());
            download = null;
        }
        if (download != null || queue.isEmpty()) return;
        String id = queue.iterator().next();
        queue.remove(id);
        var info = catalog.get(id);
        if (info == null) return;
        download = new Download(nextRequest(), info);
        send.accept(new DesignPayloads.Fetch(download.request, id, info.hash(), 0));
    }

    public void reload() {
        pages.clear();
        failed.clear();
        queue.clear();
        download = null;
    }

    public void clear() {
        reload();
        catalog = Map.of();
        upload = null;
        finished = null;
    }
}
