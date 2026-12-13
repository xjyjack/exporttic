package exporttic;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.ByteArrayInputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

public final class TextureAnimation {

    public final int[] indices;
    public final int[] delaysMs;

    private TextureAnimation(int[] indices, int[] delaysMs) {
        this.indices = indices;
        this.delaysMs = delaysMs;
    }

    public static TextureAnimation parse(byte[] metaBytes, int frameCount) {
        int frametime = 1;
        List<Integer> order = new ArrayList<Integer>();
        List<Integer> times = new ArrayList<Integer>();

        JsonObject meta = toJson(metaBytes);
        if (meta != null && meta.has("animation") && meta.get("animation").isJsonObject()) {
            JsonObject animation = meta.getAsJsonObject("animation");
            if (animation.has("frametime")) {
                try {
                    frametime = animation.get("frametime").getAsInt();
                } catch (Throwable ignored) {
                }
            }
            if (animation.has("frames") && animation.get("frames").isJsonArray()) {
                JsonArray frames = animation.getAsJsonArray("frames");
                for (JsonElement element : frames) {
                    if (element.isJsonObject()) {
                        JsonObject frame = element.getAsJsonObject();
                        int index = frame.has("index") ? frame.get("index").getAsInt() : 0;
                        int time = frame.has("time") ? frame.get("time").getAsInt() : frametime;
                        order.add(index);
                        times.add(time);
                    } else {
                        try {
                            order.add(element.getAsInt());
                            times.add(frametime);
                        } catch (Throwable ignored) {
                        }
                    }
                }
            }
        }

        if (order.isEmpty()) {
            for (int i = 0; i < frameCount; i++) {
                order.add(i);
                times.add(frametime);
            }
        }

        int[] indices = new int[order.size()];
        int[] delays = new int[order.size()];
        int cursor = 0;
        for (int i = 0; i < order.size(); i++) {
            int index = order.get(i);
            if (index < 0 || index >= frameCount) {
                continue;
            }
            indices[cursor] = index;
            delays[cursor] = Math.max(1, times.get(i)) * 50;
            cursor++;
        }
        if (cursor == 0) {
            return null;
        }
        if (cursor != indices.length) {
            int[] trimmedIndices = new int[cursor];
            int[] trimmedDelays = new int[cursor];
            System.arraycopy(indices, 0, trimmedIndices, 0, cursor);
            System.arraycopy(delays, 0, trimmedDelays, 0, cursor);
            return new TextureAnimation(trimmedIndices, trimmedDelays);
        }
        return new TextureAnimation(indices, delays);
    }

    private static JsonObject toJson(byte[] bytes) {
        if (bytes == null) {
            return null;
        }
        try {
            JsonElement element = new JsonParser().parse(
                    new InputStreamReader(new ByteArrayInputStream(bytes), StandardCharsets.UTF_8));
            return element != null && element.isJsonObject() ? element.getAsJsonObject() : null;
        } catch (Throwable t) {
            return null;
        }
    }
}
