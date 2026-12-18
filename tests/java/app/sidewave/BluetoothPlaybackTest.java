package app.sidewave;

public final class BluetoothPlaybackTest {
    private static final int BT = 3;

    public static void main(String[] args) {
        var track = new BluetoothPlayback(BT);
        track.update("source", BT);
        track.update("title", " Song ");
        track.update("artist", "Artist");
        track.update("album", "Album");
        track.update("durationSec", 234.567);
        track.update("phoneConnected", true);
        track.update("playing", true);
        track.update("positionSec", 9.125);
        assert !track.active() : "Waiting for FYT registration";
        track.update("fyt", true);
        assert track.active() && track.playing;
        assert track.durationMs == 234567 && track.positionMs == 9125;
        track.update("playing", false);
        track.update("title", "");
        track.update("artist", "  ");
        assert track.active() && !track.playing : "Widgets must be able to resume";
        assert track.title.equals("Song") && track.artist.equals("Artist") && track.album.equals("Album");
        track.update("title", "Song");
        assert track.positionMs == 9125 : "Repeated ID3 subscription";
        track.update("title", "New track");
        assert track.positionMs == 0;
        track.update("durationSec", 0);
        track.update("positionSec", -0.001);
        assert track.durationMs == 0 && track.positionMs == -1;

        track.update("source", 1);
        track.update("playing", true);
        assert !track.active() : "FM";
        track.update("source", 0);
        assert !track.active() : "No selected source";
        track.update("source", BT);
        assert track.active();
        track.update("acc", false);
        assert !track.active() : "Ignition off";
        track.update("acc", true);
        assert track.active();

        track.update("phoneConnected", false);
        track.update("title", "Late broadcast");
        track.update("playing", true);
        assert !track.active();
        track.update("phoneConnected", true);
        assert !track.active() && !track.playing;
        assert track.title.isEmpty() && track.artist.isEmpty() && track.album.isEmpty();
        assert track.durationMs == 0 && track.positionMs == -1;
        track.update("playing", true);
        assert track.active() : "Playback can precede ID3";
        track.update("playing", false);
        assert track.active() && !track.playing : "Paused live stream without ID3 must still offer Play";
        track.update("source", 1);
        track.update("source", BT);
        assert !track.active() : "Do not show a stale empty stream after switching sources";
        track.update("playing", true);
        track.update("fyt", false);
        assert !track.active();
        track.update("fyt", true);
        track.update("title", "Another phone");
        track.update("phoneConnected", true);
        assert !track.active() : "Source must be confirmed again";
        track.update("source", BT);
        assert track.active() && !track.playing;
    }
}
