package by.belgeeby.linkbridge.car;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ResolveInfo;
import android.content.pm.ServiceInfo;
import android.media.browse.MediaBrowser;
import android.media.browse.MediaBrowser.MediaItem;
import android.media.session.MediaController;
import android.media.session.PlaybackState;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** One selection per request. Use only IDs returned by the installed Yandex service. */
public final class FtCollection {
    public interface Result { void onResult(String message); }
    private static final String PKG = "ru.yandex.music";
    private static final String TAG = "FtCollection";
    private static final String UNAVAILABLE = "Каталог недоступен. Выберите музыку в Android Auto";
    private final Context app;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ArrayDeque<ComponentName> services = new ArrayDeque<>();
    private final ArrayDeque<Node> pending = new ArrayDeque<>();
    private final Set<String> seen = new HashSet<>();
    private MediaBrowser browser;
    private Result result;
    private boolean wave;
    private int count;
    private int generation;
    private String waiting;
    private final Runnable timeout = () -> finish("Яндекс Музыка не ответила. Откройте Android Auto");

    static final class Node {
        final String id;
        final boolean selected;
        Node(String id, boolean selected) { this.id = id; this.selected = selected; }
    }

    public FtCollection(Context context) { app = context.getApplicationContext(); }

    static String title(CharSequence value) {
        return value == null ? "" : value.toString().toLowerCase(Locale.ROOT)
            .replace('ё','е').replaceAll("[^\\p{L}\\p{N}]+"," ").trim();
    }
    static boolean matches(String t, boolean wave) {
        if (wave) return t.equals("моя волна") || t.equals("my wave") || t.equals("включить мою волну");
        return t.equals("мне нравится") || t.equals("любимые треки") || t.equals("liked songs")
            || t.equals("liked tracks") || t.equals("my likes") || t.equals("my favorites");
    }
    static boolean section(String t) {
        return t.equals("главная") || t.equals("моя музыка") || t.equals("коллекция")
            || t.equals("моя коллекция") || t.equals("плейлисты") || t.equals("мои плейлисты")
            || t.equals("рекомендации") || t.equals("для вас") || t.equals("мои волны")
            || t.equals("home") || t.equals("library") || t.equals("collection")
            || t.equals("playlists") || t.equals("my music") || t.equals("for you");
    }

    public void cancel() {
        ++generation;
        result = null;
        services.clear();
        main.removeCallbacks(timeout);
        disconnect();
    }
    private void disconnect() {
        MediaBrowser b = browser;
        browser = null;
        waiting = null;
        pending.clear();
        seen.clear();
        if (b != null) try { b.disconnect(); } catch (RuntimeException ignored) {}
    }
    private void finish(String message) {
        Result r = result;
        cancel();
        if (r != null) r.onResult(message);
    }

    @SuppressWarnings("deprecation")
    public void start(boolean wantWave, Result callback) {
        cancel();
        wave = wantWave;
        result = callback;
        Intent intent = new Intent("android.media.browse.MediaBrowserService").setPackage(PKG);
        try {
            for (ResolveInfo item : app.getPackageManager().queryIntentServices(intent,0)) {
                ServiceInfo service = item.serviceInfo;
                if (service != null && service.exported && service.enabled && PKG.equals(service.packageName))
                    services.add(new ComponentName(service.packageName, service.name));
            }
        } catch (RuntimeException e) { finish(UNAVAILABLE); return; }
        main.postDelayed(timeout,8500L);
        connectNext();
    }

    private void connectNext() {
        disconnect();
        if (result == null) return;
        ComponentName service = services.poll();
        if (service == null) {
            Log.i(TAG,"No more accessible catalogues");
            finish(UNAVAILABLE);
            return;
        }
        final int request = ++generation;
        count = 0;
        try {
            browser = new MediaBrowser(app,service,new MediaBrowser.ConnectionCallback() {
                @Override public void onConnected() {
                    if (generation != request || browser == null) return;
                    try {
                        pending.add(new Node(browser.getRoot(),false));
                        next();
                    } catch (RuntimeException e) { connectNext(); }
                }
                @Override public void onConnectionFailed() {
                    if (generation == request) {
                        Log.i(TAG,"Catalogue connection rejected");
                        connectNext();
                    }
                }
                @Override public void onConnectionSuspended() {
                    if (generation == request) connectNext();
                }
            },null);
            browser.connect();
        } catch (RuntimeException e) { connectNext(); }
    }

    private void next() {
        if (browser == null || result == null) return;
        Node n;
        do { n = pending.poll(); } while (n != null && !seen.add(n.id));
        if (n == null || ++count > 16) {
            Log.i(TAG,"Requested section not exposed");
            connectNext();
            return;
        }
        final Node node = n;
        final MediaBrowser b = browser;
        waiting = node.id;
        try {
            b.subscribe(node.id,new MediaBrowser.SubscriptionCallback() {
                private boolean valid(String parent) {
                    if (browser != b || !parent.equals(waiting)) return false;
                    waiting = null;
                    try { b.unsubscribe(parent); } catch (RuntimeException ignored) {}
                    return true;
                }
                @Override public void onError(String parent) {
                    if (valid(parent)) next();
                }
                @Override public void onChildrenLoaded(String parent,List<MediaItem> items) {
                    if (!valid(parent)) return;
                    try { inspect(items,node); } catch (RuntimeException e) { finish(UNAVAILABLE); }
                }
            });
        } catch (RuntimeException e) { next(); }
    }

    private void inspect(List<MediaItem> items, Node node) {
        MediaItem first = null;
        for (MediaItem item : items) {
            String id = item.getMediaId();
            if (id == null || id.isEmpty()) continue;
            String name = title(item.getDescription().getTitle());
            if (node.selected) {
                if (item.isPlayable() && (matches(name,wave) || name.equals("слушать")
                    || name.equals("слушать все") || name.equals("play all"))) { play(id); return; }
                if (!wave && first == null && item.isPlayable() && !item.isBrowsable()) first = item;
            } else if (matches(name,wave)) {
                if (item.isPlayable()) { play(id); return; }
                if (item.isBrowsable()) pending.addFirst(new Node(id,true));
            } else if (item.isBrowsable() && (section(name) || count == 1 && items.size() <= 8)) {
                pending.addLast(new Node(id,false));
            }
        }
        if (first != null) { play(first.getMediaId()); return; }
        next();
    }
    private void play(String id) {
        if (browser == null || result == null) return;
        MediaController player = new MediaController(app,browser.getSessionToken());
        if (!PKG.equals(player.getPackageName())) { finish(UNAVAILABLE); return; }
        PlaybackState state = player.getPlaybackState();
        if (state != null && state.getActions() != 0 &&
            (state.getActions() & PlaybackState.ACTION_PLAY_FROM_MEDIA_ID) == 0) {
            Log.i(TAG,"Session does not advertise playFromMediaId");
        }
        player.getTransportControls().playFromMediaId(id,null);
        Log.i(TAG,"Selection sent to Yandex");
        finish("");
    }
}
