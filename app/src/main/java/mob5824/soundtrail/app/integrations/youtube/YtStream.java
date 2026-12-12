package mob5824.soundtrail.app.integrations.youtube;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** A directly playable audio stream resolved from YouTube Music. */
public final class YtStream {
    /** One candidate stream URL paired with the exact HTTP headers it requires. */
    public static final class StreamOption {
        public final String url;
        public final Map<String, String> headers;
        public final boolean hls;

        public StreamOption(String url, Map<String, String> headers, boolean hls) {
            this.url = url == null ? "" : url;
            this.headers = headers == null
                    ? Collections.<String, String>emptyMap()
                    : Collections.unmodifiableMap(new LinkedHashMap<>(headers));
            this.hls = hls;
        }
    }

    public String url = "";
    public String mimeType = "";
    public int bitrate = 0;
    public boolean hls = false;
    public String hlsManifestUrl = "";
    public String sourceLabel = "";

    public String title = "";
    public String author = "";
    public String album = "";
    public String artworkUrl = "";
    public long durationSec = 0L;

    public final Map<String, String> headers = new LinkedHashMap<>();
    /** Ordered backup stream candidates tried if the primary URL fails or stalls in MediaPlayer. */
    public final List<StreamOption> fallbacks = new ArrayList<>();

    public boolean hasStream() {
        return url != null && !url.isEmpty();
    }

    /** Primary stream followed by deduplicated fallback options, each with its own headers. */
    public List<StreamOption> allOptions() {
        List<StreamOption> out = new ArrayList<>();
        if (hasStream()) {
            out.add(new StreamOption(url, headers, hls));
        }
        for (StreamOption option : fallbacks) {
            if (option == null || option.url.isEmpty()) {
                continue;
            }
            boolean duplicate = false;
            String range = option.headers.get("Range");
            for (StreamOption existing : out) {
                String existingRange = existing.headers.get("Range");
                if (existing.url.equals(option.url)
                        && (range == null ? existingRange == null : range.equals(existingRange))) {
                    duplicate = true;
                    break;
                }
            }
            if (!duplicate) {
                out.add(option);
            }
        }
        return out;
    }
}
