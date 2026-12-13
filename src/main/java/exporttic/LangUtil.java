package exporttic;

import java.lang.reflect.Field;
import java.util.Locale;

public final class LangUtil {

    private LangUtil() {
    }

    public static String detectLanguage() {
        try {
            Class<?> minecraftClass = Class.forName("net.minecraft.client.Minecraft");
            Object mc = minecraftClass.getMethod("getMinecraft").invoke(null);
            if (mc != null) {
                Field settingsField = minecraftClass.getField("gameSettings");
                Object settings = settingsField.get(mc);
                Field languageField = settings.getClass().getField("language");
                String language = (String) languageField.get(settings);
                if (language != null && !language.isEmpty()) {
                    return normalize(language);
                }
            }
        } catch (Throwable ignored) {
        }

        String language = System.getProperty("user.language");
        String country = System.getProperty("user.country");
        if (language != null && !language.isEmpty()) {
            return normalize(country == null || country.isEmpty() ? language : language + "_" + country);
        }
        return "en_us";
    }

    public static String normalize(String code) {
        if (code == null || code.isEmpty()) {
            return "en_us";
        }
        return code.trim().replace('-', '_').toLowerCase(Locale.ROOT);
    }
}
