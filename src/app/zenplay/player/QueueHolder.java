package app.zenplay.player;

import java.util.ArrayList;

/** Static hand-off of the current queue between activities / service. */
public class QueueHolder {
    public static ArrayList<MediaItem> videoQueue = new ArrayList<>();
    public static int videoIndex = 0;
    public static ArrayList<MediaItem> musicQueue = new ArrayList<>();
    public static int musicIndex = 0;
}
