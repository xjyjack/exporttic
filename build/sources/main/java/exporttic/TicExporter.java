package exporttic;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.fluids.Fluid;
import net.minecraftforge.fml.common.FMLCommonHandler;
import net.minecraftforge.fml.common.ModContainer;
import slimeknights.tconstruct.library.TinkerRegistry;
import slimeknights.tconstruct.library.materials.IMaterialStats;
import slimeknights.tconstruct.library.materials.Material;
import slimeknights.tconstruct.library.traits.ITrait;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

public final class TicExporter {

    private static final Gson GSON = new GsonBuilder()
            .setPrettyPrinting()
            .disableHtmlEscaping()
            .create();

    private TicExporter() {
    }

    public static final class ExportResult {
        public final int count;
        public final int textures;
        public final String language;
        public final File json;

        ExportResult(int count, int textures, String language, File json) {
            this.count = count;
            this.textures = textures;
            this.language = language;
            this.json = json;
        }
    }

    public static ExportResult export(File runDir, String languageCode) throws IOException {
        String language = LangUtil.normalize(languageCode);

        JsonObject root = new JsonObject();
        root.addProperty("generator", "exporttic");
        root.addProperty("mod_version", ExportTic.VERSION);
        root.addProperty("language", language);
        root.addProperty("exported_at", new SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(new Date()));

        Collection<Material> materials = TinkerRegistry.getAllMaterials();
        root.addProperty("material_count", materials == null ? 0 : materials.size());

        File outDir = new File(runDir, "dumps");
        if (!outDir.isDirectory() && !outDir.mkdirs()) {
            throw new IOException("Cannot create output directory: " + outDir.getAbsolutePath());
        }
        File textureDir = new File(outDir, "textures");
        boolean exportTextures = FMLCommonHandler.instance().getSide().isClient();

        Map<String, List<Material>> groups = new LinkedHashMap<String, List<Material>>();
        if (materials != null) {
            for (Material material : materials) {
                if (material == null || isInternal(material) || isDisabled(material)) {
                    continue;
                }
                String key = groupKey(material);
                List<Material> group = groups.get(key);
                if (group == null) {
                    group = new ArrayList<Material>();
                    groups.put(key, group);
                }
                group.add(material);
            }
        }

        JsonArray array = new JsonArray();
        int textures = 0;
        for (List<Material> group : groups.values()) {
            array.add(materialJson(group));
            if (exportTextures) {
                textures += TextureExporter.export(textureDir, group.get(0));
            }
        }
        root.add("materials", array);

        File jsonFile = new File(outDir, "tic_materials.json");
        writeUtf8(jsonFile, GSON.toJson(root));
        return new ExportResult(array.size(), textures, language, jsonFile);
    }

    private static JsonObject materialJson(List<Material> group) {
        Material material = group.get(0);
        JsonObject out = new JsonObject();
        String id = str(material.getIdentifier());
        out.addProperty("id", id);
        out.addProperty("name", materialName(material));
        out.addProperty("source_mod", sourceMod(material));

        JsonObject properties = new JsonObject();
        properties.addProperty("craftable", material.isCraftable());
        properties.addProperty("castable", material.isCastable());
        properties.addProperty("text_color", material.materialTextColor);
        Fluid fluid = material.getFluid();
        properties.addProperty("fluid", fluid == null ? null : fluid.getName());
        properties.addProperty("representative_item", itemKey(material.getRepresentativeItem()));
        out.add("properties", properties);

        Set<String> parts = new LinkedHashSet<String>();
        Map<String, String> statIds = new LinkedHashMap<String, String>();
        JsonObject stats = new JsonObject();
        for (Material member : group) {
            for (IMaterialStats stat : member.getAllStats()) {
                if (stat == null) {
                    continue;
                }
                String statId = str(stat.getIdentifier());
                String part = statId.toLowerCase(Locale.ROOT);
                if (part.isEmpty() || stats.has(part)) {
                    continue;
                }
                JsonArray info = strings(stat::getLocalizedInfo);
                if (info.size() == 0) {
                    continue;
                }
                parts.add(part);
                statIds.put(part, statId);
                JsonObject statJson = new JsonObject();
                statJson.add("localized_info", info);
                stats.add(part, statJson);
            }
        }
        out.add("stats", stats);

        // Read the final trait list the same way the material book does: for each
        // stat that actually exists, getAllTraitsForStats(statId) returns either that
        // stat's own traits or, only when it has none, the material's global traits.
        // Global and stat-specific traits must NOT be unioned.
        JsonObject traitsByPart = new JsonObject();
        Set<String> materialTraits = new LinkedHashSet<String>();
        for (String part : parts) {
            JsonArray list = new JsonArray();
            String statId = statIds.containsKey(part) ? statIds.get(part) : part;
            for (Material member : group) {
                try {
                    for (ITrait trait : member.getAllTraitsForStats(statId)) {
                        if (trait == null) {
                            continue;
                        }
                        String traitId = clean(call(trait::getIdentifier));
                        if (!traitId.isEmpty() && !contains(list, traitId)) {
                            list.add(traitId);
                            materialTraits.add(traitId);
                        }
                    }
                } catch (Throwable ignored) {
                }
            }
            if (list.size() > 0) {
                traitsByPart.add(part, list);
            }
        }
        if (!materialTraits.isEmpty()) {
            out.add("traits", strings(materialTraits));
        }
        if (traitsByPart.size() > 0) {
            out.add("trait_groups", traitsByPart);
        }
        return out;
    }

    private static boolean isInternal(Material material) {
        return str(material.getIdentifier()).startsWith("_internal");
    }

    private static boolean isHidden(Material material) {
        try {
            return material.isHidden();
        } catch (Throwable t) {
            return false;
        }
    }

    private static boolean isDisabled(Material material) {
        try {
            if (material.isCraftable() || material.isCastable()) {
                return false;
            }
            return material.getAllStats().isEmpty() && material.getAllTraits().isEmpty();
        } catch (Throwable t) {
            return false;
        }
    }

    private static String groupKey(Material material) {
        String id = str(material.getIdentifier());
        String representative = itemKey(material.getRepresentativeItem());
        String source = str(sourceMod(material)).toLowerCase(Locale.ROOT);
        // ArmoryExpansion registers several armor-only materials that share the same
        // representative item; those are aliases and must be merged. Unrelated materials
        // such as Moretcon's unique sword materials also share a representative item,
        // but merging them would mix their traits, so keep them separate by id.
        if (source.startsWith("armoryexpansion") && !representative.isEmpty()) {
            return "rep:" + representative;
        }
        return "id:" + id;
    }

    private static String materialName(Material material) {
        String unique = translate("uniquetoolpart." + str(material.getIdentifier()) + ".name");
        if (unique != null) {
            return clean(unique);
        }
        return clean(call(material::getLocalizedName));
    }

    private static String translate(String key) {
        try {
            String value = net.minecraft.util.text.translation.I18n.translateToLocal(key);
            if (value != null && !value.isEmpty() && !value.equals(key)) {
                return value;
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static String itemKey(ItemStack stack) {
        String name = itemId(stack);
        if (name == null || name.isEmpty()) {
            return "";
        }
        int meta;
        try {
            meta = stack.getMetadata();
        } catch (Throwable t) {
            meta = 0;
        }
        return meta == 0 ? name : name + ":" + meta;
    }

    private static boolean contains(JsonArray array, String value) {
        for (JsonElement element : array) {
            if (value.equals(element.getAsString())) {
                return true;
            }
        }
        return false;
    }

    private static JsonArray dedupe(JsonArray input) {
        LinkedHashSet<String> seen = new LinkedHashSet<String>();
        for (JsonElement element : input) {
            seen.add(element.getAsString());
        }
        JsonArray out = new JsonArray();
        for (String value : seen) {
            out.add(value);
        }
        return out;
    }

    private static String sourceMod(Material material) {
        try {
            ModContainer container = TinkerRegistry.getTrace(material);
            if (container == null) {
                return "";
            }
            String modId = container.getModId();
            int dash = modId.indexOf('-');
            if (dash > 0) {
                String parent = modId.substring(0, dash);
                if (net.minecraftforge.fml.common.Loader.instance().getIndexedModList().containsKey(parent)) {
                    return parent;
                }
            }
            return modId;
        } catch (Throwable t) {
            return "";
        }
    }

    private static String clean(String value) {
        if (value == null || value.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == '§') {
                i++;
                continue;
            }
            if (c >= 0xE000 && c <= 0xF8FF) {
                continue;
            }
            sb.append(c);
        }
        return sb.toString().replace("\\n", "\n");
    }

    private static String call(Supplier<String> supplier) {
        try {
            return str(supplier.get());
        } catch (Throwable t) {
            return "";
        }
    }

    private static JsonArray strings(Supplier<List<String>> supplier) {
        JsonArray array = new JsonArray();
        try {
            List<String> list = supplier.get();
            if (list != null) {
                for (String value : list) {
                    String cleaned = clean(value);
                    if (!cleaned.isEmpty()) {
                        array.add(cleaned);
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return array;
    }

    private static JsonArray strings(Collection<String> values) {
        JsonArray array = new JsonArray();
        if (values == null) {
            return array;
        }
        for (String value : values) {
            String cleaned = clean(value);
            if (!cleaned.isEmpty()) {
                array.add(cleaned);
            }
        }
        return array;
    }

    private static String itemId(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return "";
        }
        try {
            ResourceLocation name = stack.getItem().getRegistryName();
            return name == null ? stack.getItem().getClass().getName() : name.toString();
        } catch (Throwable t) {
            return "";
        }
    }

    private static String str(String value) {
        return value == null ? "" : value;
    }

    private static void writeUtf8(File file, String content) throws IOException {
        Writer writer = new OutputStreamWriter(new FileOutputStream(file), StandardCharsets.UTF_8);
        try {
            writer.write(content);
        } finally {
            writer.close();
        }
    }
}
