package com.frizz.musicplayer;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.OpenableColumns;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Music Player Frizz: putar FLAC/MP3/MP4 (termasuk video) + radio streaming,
 * satu kontrol yang sama. UI dibangun programatis, tema gelap modern.
 */
public class MainActivity extends Activity {

    private static final int REQ_PICK_AUDIO = 10;
    private static final int REQ_NOTIF = 11;

    // Preset radio internet publik SomaFM (URL direct resmi somafm.com).
    private static final String[][] PRESETS = {
            {"SomaFM Groove Salad", "https://ice.somafm.com/groovesalad"},
            {"SomaFM Drone Zone", "https://ice.somafm.com/dronezone"},
            {"SomaFM Lush", "https://ice.somafm.com/lush"},
    };

    private static final int BG = Color.rgb(16, 18, 27);
    private static final int CARD = Color.rgb(30, 34, 48);
    private static final int ACCENT = Color.rgb(255, 122, 26);
    private static final int TEXT = Color.WHITE;
    private static final int MUTED = Color.rgb(170, 178, 198);

    private TextView titleView;
    private TextView formatView;
    private SurfaceView videoView;
    private TextView statusView;
    private TextView timeView;
    private SeekBar seekBar;
    private Button playButton;
    private Button shuffleButton;
    private Button repeatButton;
    private EditText urlInput;
    private ListView playlistView;
    private ArrayAdapter<String> playlistAdapter;
    private final List<String> playlistLabels = new ArrayList<>();

    private boolean userSeeking = false;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable ticker = new Runnable() {
        @Override
        public void run() {
            refreshUi();
            handler.postDelayed(this, 500);
        }
    };

    private PlayerService service() {
        return PlayerService.instance;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        startService(new Intent(this, PlayerService.class));
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_NOTIF);
        }
        buildUi();
    }

    @Override
    protected void onResume() {
        super.onResume();
        PlayerService s = service();
        if (s != null) s.setListener(this::refreshUi);
        handler.removeCallbacks(ticker);
        handler.post(ticker);
        refreshPlaylist();
        refreshUi();
    }

    @Override
    protected void onPause() {
        super.onPause();
        handler.removeCallbacks(ticker);
        // Lepas surface video; audio tetap jalan di background lewat service.
        PlayerService s = service();
        if (s != null) s.setVideoSurface(null);
        // Musik tetap jalan di background lewat PlayerService.
    }

    // ---- UI ----------------------------------------------------------------

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }

    private GradientDrawable rounded(int color, int radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radiusDp));
        return d;
    }

    private TextView label(String text, float sizeSp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(sizeSp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private Button bigButton(String text, boolean accent) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextSize(16);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setAllCaps(false);
        b.setTextColor(accent ? Color.WHITE : TEXT);
        b.setBackground(rounded(accent ? ACCENT : CARD, 16));
        b.setPadding(dp(8), dp(10), dp(8), dp(10));
        b.setMinHeight(dp(52));
        return b;
    }

    private LinearLayout.LayoutParams rowParams(float weight, int marginEndDp) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, weight);
        if (marginEndDp > 0) p.setMarginEnd(dp(marginEndDp));
        return p;
    }

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);
        root.setPadding(dp(16), dp(16), dp(16), dp(12));

        TextView header = label("Music Player Frizz", 24, TEXT, true);
        root.addView(header);
        TextView sub = label("FLAC · MP3 · MP4 · OGG · WAV + radio streaming", 13, MUTED, false);
        sub.setPadding(0, dp(2), 0, dp(12));
        root.addView(sub);

        // Kartu now playing
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(rounded(CARD, 20));
        card.setPadding(dp(16), dp(14), dp(16), dp(14));

        titleView = label("Belum ada lagu", 19, TEXT, true);
        titleView.setMaxLines(2);
        card.addView(titleView);
        formatView = label("", 12, ACCENT, true);
        formatView.setPadding(0, dp(2), 0, 0);
        card.addView(formatView);
        // Area video untuk MP4 bertrek video; tersembunyi untuk audio murni.
        videoView = new SurfaceView(this);
        videoView.setVisibility(View.GONE);
        LinearLayout.LayoutParams videoParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(190));
        videoParams.topMargin = dp(10);
        videoView.setLayoutParams(videoParams);
        videoView.getHolder().addCallback(new SurfaceHolder.Callback() {
            @Override
            public void surfaceCreated(SurfaceHolder holder) {
                PlayerService s = service();
                if (s != null) s.setVideoSurface(holder.getSurface());
            }

            @Override
            public void surfaceChanged(SurfaceHolder holder, int format,
                                       int width, int height) {
                PlayerService s = service();
                if (s != null) s.setVideoSurface(holder.getSurface());
            }

            @Override
            public void surfaceDestroyed(SurfaceHolder holder) {
                PlayerService s = service();
                if (s != null) s.setVideoSurface(null);
            }
        });
        card.addView(videoView);
        statusView = label("", 13, MUTED, false);
        statusView.setPadding(0, dp(4), 0, dp(8));
        card.addView(statusView);

        seekBar = new SeekBar(this);
        seekBar.setMax(1000);
        seekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) {
                if (fromUser) {
                    PlayerService s = service();
                    if (s != null && s.durationMs() > 0) {
                        timeView.setText(formatTime(progress * s.durationMs() / 1000)
                                + " / " + formatTime(s.durationMs()));
                    }
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar sb) { userSeeking = true; }

            @Override
            public void onStopTrackingTouch(SeekBar sb) {
                userSeeking = false;
                PlayerService s = service();
                if (s != null && s.durationMs() > 0) {
                    s.seekTo(sb.getProgress() * s.durationMs() / 1000);
                }
            }
        });
        card.addView(seekBar);
        timeView = label("0:00 / 0:00", 12, MUTED, false);
        timeView.setGravity(Gravity.END);
        card.addView(timeView);

        LinearLayout controls = new LinearLayout(this);
        controls.setOrientation(LinearLayout.HORIZONTAL);
        controls.setPadding(0, dp(8), 0, 0);
        Button prevButton = bigButton("⏮", false);
        prevButton.setTextSize(22);
        prevButton.setOnClickListener(v -> {
            PlayerService s = service();
            if (s != null) s.prev();
        });
        playButton = bigButton("▶ Putar", true);
        playButton.setTextSize(19);
        playButton.setOnClickListener(v -> {
            PlayerService s = service();
            if (s != null) s.toggle();
            else toast("Player belum siap, coba lagi sebentar");
        });
        Button nextButton = bigButton("⏭", false);
        nextButton.setTextSize(22);
        nextButton.setOnClickListener(v -> {
            PlayerService s = service();
            if (s != null) s.next(false);
        });
        controls.addView(prevButton, rowParams(1f, 8));
        controls.addView(playButton, rowParams(1.6f, 8));
        controls.addView(nextButton, rowParams(1f, 0));
        card.addView(controls);

        LinearLayout modes = new LinearLayout(this);
        modes.setOrientation(LinearLayout.HORIZONTAL);
        modes.setPadding(0, dp(8), 0, 0);
        shuffleButton = bigButton("Shuffle: Mati", false);
        shuffleButton.setTextSize(13);
        shuffleButton.setOnClickListener(v -> {
            PlayerService s = service();
            if (s == null) return;
            s.shuffle = !s.shuffle;
            refreshUi();
        });
        repeatButton = bigButton("Repeat: Mati", false);
        repeatButton.setTextSize(13);
        repeatButton.setOnClickListener(v -> {
            PlayerService s = service();
            if (s == null) return;
            s.repeatMode = (s.repeatMode + 1) % 3;
            refreshUi();
        });
        modes.addView(shuffleButton, rowParams(1f, 8));
        modes.addView(repeatButton, rowParams(1f, 0));
        card.addView(modes);
        root.addView(card);

        Button pickButton = bigButton("📂 Pilih Lagu dari HP (boleh banyak)", true);
        LinearLayout.LayoutParams pickParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pickParams.topMargin = dp(12);
        pickButton.setLayoutParams(pickParams);
        pickButton.setOnClickListener(v -> pickAudio());
        root.addView(pickButton);

        LinearLayout playlistHeader = new LinearLayout(this);
        playlistHeader.setOrientation(LinearLayout.HORIZONTAL);
        playlistHeader.setGravity(Gravity.CENTER_VERTICAL);
        playlistHeader.setPadding(0, dp(14), 0, dp(6));
        TextView playlistTitle = label("Playlist", 16, TEXT, true);
        playlistHeader.addView(playlistTitle, rowParams(1f, 8));
        Button clearButton = bigButton("🗑 Hapus Playlist", false);
        clearButton.setTextSize(12);
        clearButton.setMinHeight(dp(40));
        clearButton.setOnClickListener(v -> confirmClearPlaylist());
        playlistHeader.addView(clearButton, rowParams(0.9f, 0));
        root.addView(playlistHeader);

        playlistView = new ListView(this);
        playlistView.setBackground(rounded(CARD, 16));
        playlistView.setDividerHeight(1);
        playlistAdapter = new ArrayAdapter<String>(this,
                android.R.layout.simple_list_item_1, playlistLabels) {
            @Override
            public View getView(int position, View convertView, ViewGroup parent) {
                TextView row = (TextView) super.getView(position, convertView, parent);
                PlayerService s = service();
                boolean current = s != null && position == s.currentIndex;
                row.setTextColor(current ? ACCENT : TEXT);
                row.setTextSize(15);
                row.setPadding(dp(14), dp(12), dp(14), dp(12));
                row.setTypeface(current ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
                return row;
            }
        };
        playlistView.setAdapter(playlistAdapter);
        playlistView.setOnItemClickListener((parent, view, position, id) -> {
            PlayerService s = service();
            if (s != null) s.playTrack(position);
        });
        LinearLayout.LayoutParams listParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        playlistView.setLayoutParams(listParams);
        root.addView(playlistView);

        TextView streamTitle = label("Radio Streaming", 16, TEXT, true);
        streamTitle.setPadding(0, dp(14), 0, dp(6));
        root.addView(streamTitle);

        LinearLayout presets = new LinearLayout(this);
        presets.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < PRESETS.length; i++) {
            final String name = PRESETS[i][0];
            final String url = PRESETS[i][1];
            Button preset = bigButton(name.replace("SomaFM ", "📻 "), false);
            preset.setTextSize(12);
            preset.setOnClickListener(v -> playStreamUrl(url, name));
            presets.addView(preset, rowParams(1f, i < PRESETS.length - 1 ? 8 : 0));
        }
        root.addView(presets);

        LinearLayout urlRow = new LinearLayout(this);
        urlRow.setOrientation(LinearLayout.HORIZONTAL);
        urlRow.setPadding(0, dp(8), 0, 0);
        urlInput = new EditText(this);
        urlInput.setHint("Tempel URL stream audio http(s)://...");
        urlInput.setHintTextColor(MUTED);
        urlInput.setTextColor(TEXT);
        urlInput.setTextSize(14);
        urlInput.setSingleLine(true);
        urlInput.setInputType(InputType.TYPE_TEXT_VARIATION_URI);
        urlInput.setBackground(rounded(CARD, 14));
        urlInput.setPadding(dp(12), dp(10), dp(12), dp(10));
        Button streamButton = bigButton("Putar Stream", true);
        streamButton.setTextSize(14);
        streamButton.setOnClickListener(v -> {
            String url = urlInput.getText().toString().trim();
            if (url.isEmpty()) {
                toast("Isi URL stream-nya dulu ya");
                return;
            }
            if (!url.startsWith("http://") && !url.startsWith("https://")) {
                url = "https://" + url;
            }
            playStreamUrl(url, "Streaming: " + url);
        });
        urlRow.addView(urlInput, rowParams(2.2f, 8));
        urlRow.addView(streamButton, rowParams(1f, 0));
        root.addView(urlRow);

        setContentView(root);
    }

    // ---- Aksi --------------------------------------------------------------

    private void toast(String text) {
        Toast.makeText(this, text, Toast.LENGTH_LONG).show();
    }

    private void playStreamUrl(String url, String title) {
        PlayerService s = service();
        if (s == null) {
            startService(new Intent(this, PlayerService.class));
            toast("Player disiapkan, tekan sekali lagi ya");
            return;
        }
        s.playStream(url, title);
        refreshPlaylist();
        refreshUi();
    }

    private void confirmClearPlaylist() {
        PlayerService s = service();
        if (s == null || s.playlist.isEmpty()) {
            toast("Playlist sudah kosong");
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("Hapus Playlist?")
                .setMessage("Semua lagu dan stasiun di playlist akan dihapus "
                        + "dari daftar tersimpan. File aslinya di HP tidak ikut terhapus.")
                .setPositiveButton("Hapus", (dialog, which) -> {
                    PlayerService svc = service();
                    if (svc != null) svc.clearPlaylist();
                    refreshPlaylist();
                    refreshUi();
                    toast("Playlist dihapus");
                })
                .setNegativeButton("Batal", null)
                .show();
    }

    // Format yang diterima pemilih file. audio/* saja sering menyembunyikan
    // .flac dan .mp4 di sebagian file manager, jadi tipe spesifik didaftarkan
    // eksplisit; hasil pilihan tetap difilter ekstensi/MIME di kode.
    private static final String[] PICK_MIME_TYPES = {
            "audio/*",
            "audio/flac", "audio/x-flac",
            "audio/mpeg",
            "audio/mp4", "audio/x-m4a",
            "video/mp4",
            "audio/ogg", "application/ogg",
            "audio/wav", "audio/x-wav",
            "audio/aac",
            "audio/opus",
            "audio/3gpp", "audio/amr",
    };

    private void pickAudio() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        intent.putExtra(Intent.EXTRA_MIME_TYPES, PICK_MIME_TYPES);
        intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        try {
            startActivityForResult(intent, REQ_PICK_AUDIO);
        } catch (Exception e) {
            toast("Tidak bisa membuka pemilih file: " + e.getMessage());
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQ_PICK_AUDIO || resultCode != RESULT_OK || data == null) return;

        List<Uri> uris = new ArrayList<>();
        ClipData clip = data.getClipData();
        if (clip != null) {
            for (int i = 0; i < clip.getItemCount(); i++) {
                Uri uri = clip.getItemAt(i).getUri();
                if (uri != null) uris.add(uri);
            }
        } else if (data.getData() != null) {
            uris.add(data.getData());
        }
        if (uris.isEmpty()) return;

        PlayerService s = service();
        if (s == null) {
            toast("Player belum siap, coba pilih lagu lagi");
            return;
        }
        int firstAdded = s.playlist.size();
        int added = 0;
        int rejected = 0;
        for (Uri uri : uris) {
            String fileName = queryDisplayName(uri);
            String format = detectFormat(uri, fileName);
            if (format == null) {
                rejected++;
                continue;
            }
            try {
                getContentResolver().takePersistableUriPermission(
                        uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
            } catch (Exception ignored) { }
            s.playlist.add(new PlayerService.Track(
                    uri.toString(), displayTitle(uri, fileName), false, format));
            added++;
        }
        s.savePlaylist();
        refreshPlaylist();
        if (added == 0) {
            toast("Tidak ada file yang didukung. Pakai FLAC, MP3, MP4/M4A, "
                    + "OGG, WAV, AAC, atau OPUS ya");
            return;
        }
        toast(added + " lagu ditambahkan ke playlist"
                + (rejected > 0 ? " (" + rejected + " file dilewati)" : ""));
        if (s.currentIndex < 0) {
            s.playTrack(firstAdded);
        }
        refreshUi();
    }

    private String queryDisplayName(Uri uri) {
        Cursor cursor = null;
        try {
            cursor = getContentResolver().query(uri,
                    new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null);
            if (cursor != null && cursor.moveToFirst()) {
                int idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (idx >= 0) return cursor.getString(idx);
            }
        } catch (Exception ignored) {
        } finally {
            if (cursor != null) cursor.close();
        }
        return null;
    }

    /**
     * Deteksi format dari ekstensi nama file, lalu MIME type dari provider.
     * Mengembalikan label format (FLAC/MP3/MP4/...) atau null bila file
     * bukan format yang didukung MediaPlayer.
     */
    private String detectFormat(Uri uri, String fileName) {
        if (fileName != null) {
            int dot = fileName.lastIndexOf('.');
            if (dot >= 0 && dot < fileName.length() - 1) {
                String ext = fileName.substring(dot + 1).toLowerCase(Locale.US);
                switch (ext) {
                    case "flac": return "FLAC";
                    case "mp3": return "MP3";
                    case "mp4": return "MP4";
                    case "m4a": return "M4A";
                    case "m4v": return "MP4";
                    case "ogg": case "oga": return "OGG";
                    case "wav": return "WAV";
                    case "aac": return "AAC";
                    case "opus": return "OPUS";
                    case "3gp": case "3gpp": return "3GP";
                    case "amr": return "AMR";
                    case "mid": case "midi": return "MIDI";
                    default: break;
                }
            }
        }
        try {
            String mime = getContentResolver().getType(uri);
            if (mime != null) {
                mime = mime.toLowerCase(Locale.US);
                if (mime.contains("flac")) return "FLAC";
                if (mime.equals("audio/mpeg")) return "MP3";
                if (mime.equals("video/mp4")) return "MP4";
                if (mime.equals("audio/mp4") || mime.contains("m4a")) return "M4A";
                if (mime.contains("ogg")) return "OGG";
                if (mime.contains("wav")) return "WAV";
                if (mime.contains("aac")) return "AAC";
                if (mime.contains("opus")) return "OPUS";
                if (mime.startsWith("audio/")) return "AUDIO";
                if (mime.startsWith("video/")) return "VIDEO";
            }
        } catch (Exception ignored) { }
        return null;
    }

    /** Judul dari metadata (judul - artis) bila ada, kalau tidak nama file. */
    private String displayTitle(Uri uri, String fileName) {
        MediaMetadataRetriever retriever = new MediaMetadataRetriever();
        try {
            retriever.setDataSource(this, uri);
            String title = retriever.extractMetadata(
                    MediaMetadataRetriever.METADATA_KEY_TITLE);
            String artist = retriever.extractMetadata(
                    MediaMetadataRetriever.METADATA_KEY_ARTIST);
            if (title != null && !title.trim().isEmpty()) {
                return (artist != null && !artist.trim().isEmpty())
                        ? title.trim() + " — " + artist.trim()
                        : title.trim();
            }
        } catch (Exception ignored) {
        } finally {
            try { retriever.release(); } catch (Exception ignored) { }
        }

        if (fileName != null) {
            int dot = fileName.lastIndexOf('.');
            return dot > 0 ? fileName.substring(0, dot) : fileName;
        }
        return "Lagu tanpa judul";
    }

    // ---- Refresh tampilan --------------------------------------------------

    private String formatTime(int ms) {
        if (ms < 0) ms = 0;
        int totalSec = ms / 1000;
        return String.format(Locale.US, "%d:%02d", totalSec / 60, totalSec % 60);
    }

    private void refreshPlaylist() {
        PlayerService s = service();
        playlistLabels.clear();
        if (s != null) {
            for (int i = 0; i < s.playlist.size(); i++) {
                PlayerService.Track t = s.playlist.get(i);
                playlistLabels.add((i + 1) + ". [" + t.format + "] " + t.title);
            }
        }
        if (playlistAdapter != null) playlistAdapter.notifyDataSetChanged();
    }

    private void refreshUi() {
        PlayerService s = service();
        if (s == null || titleView == null) return;

        PlayerService.Track track = s.currentTrack();
        titleView.setText(track != null ? track.title : "Belum ada lagu");
        formatView.setText(track != null ? "Format: " + track.format : "");
        boolean showVideo = track != null && !track.isStream && s.hasVideo();
        if (showVideo) {
            // Sesuaikan tinggi area video dengan rasio aspek aslinya.
            int width = videoView.getWidth();
            if (width > 0 && s.videoWidth > 0) {
                int height = width * s.videoHeight / s.videoWidth;
                height = Math.max(dp(120), Math.min(dp(280), height));
                ViewGroup.LayoutParams lp = videoView.getLayoutParams();
                if (lp.height != height) {
                    lp.height = height;
                    videoView.setLayoutParams(lp);
                }
            }
            if (videoView.getVisibility() != View.VISIBLE) {
                videoView.setVisibility(View.VISIBLE);
            }
        } else if (videoView.getVisibility() != View.GONE) {
            videoView.setVisibility(View.GONE);
        }
        String status = s.statusText;
        if (s.buffering) status = "Buffering...";
        if (track != null && track.isStream && s.isPlaying()) {
            status = "Streaming langsung (LIVE)";
        }
        statusView.setText(status);
        playButton.setText(s.isPlaying() ? "⏸ Jeda" : "▶ Putar");
        shuffleButton.setText("Shuffle: " + (s.shuffle ? "Nyala" : "Mati"));
        shuffleButton.setTextColor(s.shuffle ? ACCENT : TEXT);
        String[] repeatLabels = {"Mati", "Semua", "Satu lagu"};
        repeatButton.setText("Repeat: " + repeatLabels[s.repeatMode]);
        repeatButton.setTextColor(s.repeatMode != 0 ? ACCENT : TEXT);

        int duration = s.durationMs();
        int position = s.positionMs();
        if (track != null && track.isStream) {
            seekBar.setEnabled(false);
            if (!userSeeking) seekBar.setProgress(0);
            timeView.setText("LIVE");
        } else if (duration > 0) {
            seekBar.setEnabled(true);
            if (!userSeeking) seekBar.setProgress(position * 1000 / duration);
            timeView.setText(formatTime(position) + " / " + formatTime(duration));
        } else {
            seekBar.setEnabled(false);
            if (!userSeeking) seekBar.setProgress(0);
            timeView.setText("0:00 / 0:00");
        }
        // Sorotan lagu aktif di playlist ikut berubah.
        if (playlistAdapter != null) playlistAdapter.notifyDataSetChanged();
    }
}
