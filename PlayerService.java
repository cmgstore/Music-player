package com.frizz.musicplayer;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.SharedPreferences;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;
import android.view.Surface;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Layanan pemutar: memegang MediaPlayer + playlist supaya musik tetap
 * jalan di background lewat foreground service + notifikasi sederhana.
 */
public class PlayerService extends Service {

    public static class Track {
        public final String uri;     // content:// untuk file lokal, http(s):// untuk stream
        public final String title;
        public final boolean isStream;
        public final String format;  // FLAC/MP3/MP4/M4A/OGG/WAV/AAC/OPUS/STREAM

        public Track(String uri, String title, boolean isStream) {
            this(uri, title, isStream, isStream ? "STREAM" : "AUDIO");
        }

        public Track(String uri, String title, boolean isStream, String format) {
            this.uri = uri;
            this.title = title;
            this.isStream = isStream;
            this.format = (format == null || format.trim().isEmpty())
                    ? (isStream ? "STREAM" : "AUDIO") : format.trim().toUpperCase();
        }
    }

    public interface Listener {
        void onStateChanged();
    }

    public static final String ACTION_TOGGLE = "com.frizz.musicplayer.TOGGLE";
    public static final String ACTION_NEXT = "com.frizz.musicplayer.NEXT";
    public static final String ACTION_PREV = "com.frizz.musicplayer.PREV";
    public static final String ACTION_STOP = "com.frizz.musicplayer.STOP";

    private static final String CHANNEL_ID = "pemutar_musik";
    private static final String PREFS = "frizz_playlist";
    private static final int NOTIF_ID = 1001;

    public static PlayerService instance;

    public final List<Track> playlist = new ArrayList<>();
    public int currentIndex = -1;
    public boolean shuffle = false;
    public int repeatMode = 0; // 0=off, 1=semua, 2=satu lagu
    public boolean prepared = false;
    public boolean buffering = false;
    public String statusText = "Belum ada lagu. Pilih file FLAC/MP3/MP4 atau putar radio streaming.";

    private MediaPlayer player;
    private Listener listener;
    private Surface videoSurface;
    public int videoWidth = 0;
    public int videoHeight = 0;
    private final Random random = new Random();

    public void setListener(Listener l) { listener = l; }

    /** Surface dari UI untuk trek video MP4; null saat UI tidak tampil. */
    public void setVideoSurface(Surface surface) {
        videoSurface = surface;
        try {
            if (player != null) player.setSurface(surface);
        } catch (Exception ignored) { }
    }

    public boolean hasVideo() {
        return videoWidth > 0 && videoHeight > 0;
    }

    private void notifyChanged() {
        updateNotification();
        if (listener != null) listener.onStateChanged();
    }

    @Override
    public void onCreate() {
        super.onCreate();
        instance = this;
        createChannel();
        loadPlaylist();
        player = new MediaPlayer();
        player.setWakeMode(getApplicationContext(), PowerManager.PARTIAL_WAKE_LOCK);
        player.setAudioAttributes(new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build());
        player.setOnPreparedListener(mp -> {
            prepared = true;
            buffering = false;
            try {
                videoWidth = mp.getVideoWidth();
                videoHeight = mp.getVideoHeight();
            } catch (Exception ignored) { }
            mp.start();
            statusText = "Sedang diputar";
            notifyChanged();
        });
        player.setOnCompletionListener(mp -> {
            prepared = false;
            if (repeatMode == 2 && currentIndex >= 0) {
                playTrack(currentIndex);
            } else {
                next(true);
            }
        });
        player.setOnErrorListener((mp, what, extra) -> {
            prepared = false;
            buffering = false;
            statusText = "Gagal memutar (kode " + what + "/" + extra + "). "
                    + "Cek file/URL dan koneksi internet, lalu coba lagi.";
            notifyChanged();
            return true;
        });
        player.setOnVideoSizeChangedListener((mp, width, height) -> {
            videoWidth = width;
            videoHeight = height;
            notifyChanged();
        });
        player.setOnInfoListener((mp, what, extra) -> {
            if (what == MediaPlayer.MEDIA_INFO_BUFFERING_START) buffering = true;
            if (what == MediaPlayer.MEDIA_INFO_BUFFERING_END) buffering = false;
            notifyChanged();
            return false;
        });
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && intent.getAction() != null) {
            switch (intent.getAction()) {
                case ACTION_TOGGLE: toggle(); break;
                case ACTION_NEXT: next(false); break;
                case ACTION_PREV: prev(); break;
                case ACTION_STOP:
                    stopPlayback();
                    stopForeground(true);
                    stopSelf();
                    break;
            }
        }
        return START_STICKY;
    }

    @Override
    public IBinder onBind(Intent intent) { return null; }

    @Override
    public void onDestroy() {
        if (player != null) {
            player.release();
            player = null;
        }
        if (instance == this) instance = null;
        super.onDestroy();
    }

    // ---- Kontrol pemutaran -------------------------------------------------

    public Track currentTrack() {
        if (currentIndex < 0 || currentIndex >= playlist.size()) return null;
        return playlist.get(currentIndex);
    }

    public boolean isPlaying() {
        try {
            return player != null && prepared && player.isPlaying();
        } catch (IllegalStateException e) {
            return false;
        }
    }

    public int positionMs() {
        try {
            return (player != null && prepared) ? player.getCurrentPosition() : 0;
        } catch (IllegalStateException e) {
            return 0;
        }
    }

    public int durationMs() {
        try {
            return (player != null && prepared) ? player.getDuration() : -1;
        } catch (IllegalStateException e) {
            return -1;
        }
    }

    public void playTrack(int index) {
        if (index < 0 || index >= playlist.size()) return;
        currentIndex = index;
        savePlaylist();
        Track track = playlist.get(index);
        prepared = false;
        buffering = true;
        videoWidth = 0;
        videoHeight = 0;
        statusText = track.isStream ? "Menyambung ke streaming..." : "Memuat lagu...";
        try {
            player.reset();
            try { player.setSurface(videoSurface); } catch (Exception ignored) { }
            if (track.isStream) {
                player.setDataSource(track.uri);
            } else {
                player.setDataSource(this, Uri.parse(track.uri));
            }
            startForeground(NOTIF_ID, buildNotification());
            player.prepareAsync();
        } catch (Exception e) {
            buffering = false;
            statusText = "Gagal membuka: " + e.getMessage();
        }
        notifyChanged();
    }

    /** Tambah track streaming (atau ganti yang sama) lalu langsung putar. */
    public void playStream(String url, String title) {
        for (int i = 0; i < playlist.size(); i++) {
            if (playlist.get(i).uri.equals(url)) {
                playTrack(i);
                return;
            }
        }
        playlist.add(new Track(url, title, true, "STREAM"));
        playTrack(playlist.size() - 1);
    }

    public void toggle() {
        if (currentIndex < 0) {
            if (!playlist.isEmpty()) playTrack(0);
            return;
        }
        try {
            if (!prepared) {
                playTrack(currentIndex);
            } else if (player.isPlaying()) {
                player.pause();
                statusText = "Jeda";
            } else {
                player.start();
                statusText = "Sedang diputar";
            }
        } catch (IllegalStateException e) {
            playTrack(currentIndex);
        }
        notifyChanged();
    }

    public void next(boolean fromCompletion) {
        if (playlist.isEmpty()) return;
        int nextIndex;
        if (shuffle && playlist.size() > 1) {
            do {
                nextIndex = random.nextInt(playlist.size());
            } while (nextIndex == currentIndex);
        } else {
            nextIndex = currentIndex + 1;
            if (nextIndex >= playlist.size()) {
                if (fromCompletion && repeatMode == 0) {
                    statusText = "Playlist selesai";
                    prepared = false;
                    notifyChanged();
                    return;
                }
                nextIndex = 0;
            }
        }
        playTrack(nextIndex);
    }

    public void prev() {
        if (playlist.isEmpty()) return;
        // Seperti pemutar umumnya: kalau lagu sudah jalan >3 detik, ulangi dari awal.
        if (prepared && positionMs() > 3000) {
            seekTo(0);
            return;
        }
        int prevIndex = currentIndex - 1;
        if (prevIndex < 0) prevIndex = playlist.size() - 1;
        playTrack(prevIndex);
    }

    public void seekTo(int ms) {
        try {
            if (player != null && prepared && durationMs() > 0) player.seekTo(ms);
        } catch (IllegalStateException ignored) { }
    }

    public void stopPlayback() {
        try {
            if (player != null) player.stop();
        } catch (IllegalStateException ignored) { }
        prepared = false;
        buffering = false;
        statusText = "Berhenti";
        notifyChanged();
    }

    // ---- Persistensi playlist (SharedPreferences) --------------------------
    // Playlist (URI + judul + isStream) dan index terakhir disimpan permanen,
    // jadi setelah app ditutup paksa / HP restart daftar lagu muncul lagi
    // tanpa memilih ulang. Tidak ada auto-play: user menekan Putar sendiri.
    // URI lokal memakai izin persisten dari takePersistableUriPermission.
    // Kalau izin hilang / file terhapus, track tetap tampil dan error-nya
    // ditangani saat diputar (statusText), tidak crash.

    public void savePlaylist() {
        try {
            SharedPreferences.Editor e =
                    getSharedPreferences(PREFS, MODE_PRIVATE).edit();
            e.clear();
            e.putInt("count", playlist.size());
            e.putInt("currentIndex", currentIndex);
            for (int i = 0; i < playlist.size(); i++) {
                Track t = playlist.get(i);
                e.putString("uri_" + i, t.uri);
                e.putString("title_" + i, t.title);
                e.putBoolean("stream_" + i, t.isStream);
                e.putString("format_" + i, t.format);
            }
            e.commit(); // commit (bukan apply) supaya tahan ditutup paksa
        } catch (Exception ignored) { }
    }

    private void loadPlaylist() {
        try {
            SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
            int count = prefs.getInt("count", 0);
            for (int i = 0; i < count; i++) {
                String uri = prefs.getString("uri_" + i, null);
                if (uri == null || uri.trim().isEmpty()) continue;
                String title = prefs.getString("title_" + i, "Lagu tanpa judul");
                boolean stream = prefs.getBoolean("stream_" + i, false);
                String format = prefs.getString("format_" + i,
                        stream ? "STREAM" : "AUDIO");
                playlist.add(new Track(uri, title, stream, format));
            }
            int saved = prefs.getInt("currentIndex", -1);
            currentIndex = (saved >= 0 && saved < playlist.size()) ? saved : -1;
            if (!playlist.isEmpty()) {
                statusText = "Playlist dimuat lagi (" + playlist.size()
                        + " lagu). Tekan Putar untuk melanjutkan.";
            }
        } catch (Exception ignored) {
            playlist.clear();
            currentIndex = -1;
        }
    }

    /** Kosongkan playlist + hapus simpanan permanennya. */
    public void clearPlaylist() {
        for (Track t : playlist) {
            if (!t.isStream) {
                try {
                    getContentResolver().releasePersistableUriPermission(
                            Uri.parse(t.uri), Intent.FLAG_GRANT_READ_URI_PERMISSION);
                } catch (Exception ignored) { }
            }
        }
        playlist.clear();
        currentIndex = -1;
        try {
            player.reset();
        } catch (Exception ignored) { }
        prepared = false;
        buffering = false;
        statusText = "Playlist dihapus. Pilih file FLAC/MP3/MP4 atau putar radio streaming.";
        try {
            getSharedPreferences(PREFS, MODE_PRIVATE).edit().clear().commit();
        } catch (Exception ignored) { }
        try {
            stopForeground(true);
        } catch (Exception ignored) { }
        if (listener != null) listener.onStateChanged();
    }

    // ---- Notifikasi --------------------------------------------------------

    private void createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID, "Pemutar Musik", NotificationManager.IMPORTANCE_LOW);
            channel.setDescription("Kontrol musik yang sedang diputar");
            NotificationManager nm = getSystemService(NotificationManager.class);
            if (nm != null) nm.createNotificationChannel(channel);
        }
    }

    private PendingIntent actionIntent(String action, int requestCode) {
        Intent intent = new Intent(this, PlayerService.class);
        intent.setAction(action);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            flags |= PendingIntent.FLAG_IMMUTABLE;
        }
        return PendingIntent.getService(this, requestCode, intent, flags);
    }

    private Notification buildNotification() {
        Track track = currentTrack();
        String title = track != null ? track.title : "Music Player Frizz";
        Intent openIntent = new Intent(this, MainActivity.class);
        int openFlags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            openFlags |= PendingIntent.FLAG_IMMUTABLE;
        }
        PendingIntent contentIntent = PendingIntent.getActivity(this, 0, openIntent, openFlags);

        Notification.Builder builder;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            builder = new Notification.Builder(this, CHANNEL_ID);
        } else {
            builder = new Notification.Builder(this);
        }
        builder.setContentTitle(title)
                .setContentText(isPlaying() ? "Sedang diputar" : statusText)
                .setSmallIcon(android.R.drawable.ic_media_play)
                .setContentIntent(contentIntent)
                .setOngoing(isPlaying())
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .addAction(android.R.drawable.ic_media_previous, "Sebelumnya",
                        actionIntent(ACTION_PREV, 1))
                .addAction(isPlaying()
                                ? android.R.drawable.ic_media_pause
                                : android.R.drawable.ic_media_play,
                        isPlaying() ? "Jeda" : "Putar",
                        actionIntent(ACTION_TOGGLE, 2))
                .addAction(android.R.drawable.ic_media_next, "Berikutnya",
                        actionIntent(ACTION_NEXT, 3))
                .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Berhenti",
                        actionIntent(ACTION_STOP, 4));
        return builder.build();
    }

    private void updateNotification() {
        if (currentIndex < 0) return;
        try {
            startForeground(NOTIF_ID, buildNotification());
        } catch (Exception ignored) {
            // Di beberapa versi Android startForeground dari background dibatasi;
            // playback tetap jalan, notifikasi saja yang mungkin tidak terbarui.
        }
    }
}
