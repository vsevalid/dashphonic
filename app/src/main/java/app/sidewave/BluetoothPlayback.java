package app.sidewave;

/** FYT reports each field separately, including the initial values before registration completes. */
final class BluetoothPlayback {
    private final int bluetoothSource;
    private boolean registered;
    private boolean bluetooth;
    private boolean ignition = true;
    private Boolean connected;
    private boolean playbackStarted;
    String title = "";
    String artist = "";
    String album = "";
    long durationMs;
    long positionMs = -1;
    boolean playing;

    BluetoothPlayback(int bluetoothSource) {
        this.bluetoothSource = bluetoothSource;
    }

    boolean active() {
        return registered && bluetooth && ignition && Boolean.TRUE.equals(connected)
                && (playing || playbackStarted || !title.isEmpty() || !artist.isEmpty());
    }

    void update(String key, Object value) {
        switch (key) {
            case "fyt" -> {
                registered = (boolean) value;
                if (!registered) {
                    bluetooth = false;
                    connected = null;
                    clearTrack();
                }
            }
            case "source" -> {
                bluetooth = (int) value == bluetoothSource;
                if (!bluetooth) playbackStarted = false;
            }
            case "acc" -> ignition = (boolean) value;
            case "phoneConnected" -> {
                connected = (Boolean) value;
                if (!connected) clearTrack();
            }
            default -> {
                if (!Boolean.FALSE.equals(connected)) updateTrack(key, value);
            }
        }
    }

    private void updateTrack(String key, Object value) {
        switch (key) {
            case "title" -> {
                // Some phones send blank ID3 fields on pause and never repeat them on resume.
                String next = value.toString().trim();
                if (!next.isEmpty() && !next.equals(title)) {
                    if (!title.isEmpty()) positionMs = 0;
                    title = next;
                }
            }
            case "artist" -> {
                String next = value.toString().trim();
                if (!next.isEmpty()) artist = next;
            }
            case "album" -> album = value.toString().trim();
            case "durationSec" -> durationMs = Math.max(0, millis(value));
            case "positionSec" -> positionMs = Math.max(-1, millis(value));
            case "playing" -> {
                playing = (boolean) value;
                // Live streams may never send ID3. Keep their Play button available while paused.
                if (playing) playbackStarted = true;
            }
        }
    }

    private static long millis(Object seconds) {
        return Math.round(((Number) seconds).doubleValue() * 1000);
    }

    private void clearTrack() {
        title = artist = album = "";
        durationMs = 0;
        positionMs = -1;
        playing = false;
        playbackStarted = false;
    }
}
