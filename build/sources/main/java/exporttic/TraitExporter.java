package exporttic;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.fml.common.FMLCommonHandler;
import slimeknights.mantle.util.RecipeMatch;
import slimeknights.tconstruct.library.TinkerRegistry;
import slimeknights.tconstruct.library.materials.Material;
import slimeknights.tconstruct.library.modifiers.IModifier;
import slimeknights.tconstruct.library.modifiers.ModifierAspect;
import slimeknights.tconstruct.library.traits.ITrait;
import slimeknights.tconstruct.library.tools.ToolCore;
import slimeknights.tconstruct.library.tools.ranged.BowCore;
import slimeknights.tconstruct.library.tools.ranged.ProjectileCore;

import java.io.File;
import java.io.ByteArrayOutputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

public final class TraitExporter {

    private static final Gson GSON = new GsonBuilder()
            .setPrettyPrinting()
            .disableHtmlEscaping()
            .create();

    private static final String[] CATEGORY_ORDER = {"universal", "tool", "armor", "bow", "arrow"};
    private static final int CATEGORY_COUNT = 4;

    private TraitExporter() {
    }

    public static final class TraitResult {
        public final int count;
        public final int reinforcements;
        public final int textures;
        public final String language;
        public final File json;
        public final File txt;

        TraitResult(int count, int reinforcements, int textures, String language, File json, File txt) {
            this.count = count;
            this.reinforcements = reinforcements;
            this.textures = textures;
            this.language = language;
            this.json = json;
            this.txt = txt;
        }
    }

    public static TraitResult export(File runDir, String languageCode) throws IOException {
        String language = LangUtil.normalize(languageCode);

        JsonObject root = new JsonObject();
        root.addProperty("generator", "exporttic");
        root.addProperty("mod_version", ExportTic.VERSION);
        root.addProperty("language", language);
        root.addProperty("exported_at", new SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(new Date()));

        List<ITrait> traits = collectTraits();
        Collections.sort(traits, new Comparator<ITrait>() {
            @Override
            public int compare(ITrait a, ITrait b) {
                return identifier(a).compareTo(identifier(b));
            }
        });

        root.addProperty("trait_count", traits.size());
        Map<String, Set<String>> traitCategories = buildTraitCategories();
        JsonArray array = new JsonArray();
        for (ITrait trait : traits) {
            JsonObject item = new JsonObject();
            item.addProperty("id", identifier(trait));
            item.addProperty("name", clean(callName(trait)));
            item.addProperty("desc", clean(callDesc(trait)));
            String sourceMod = sourceModId(trait.getClass());
            if (!sourceMod.isEmpty()) {
                item.addProperty("source_mod", sourceMod);
            }
            addCategories(item, traitCategories.get(identifier(trait)));
            array.add(item);
        }
        root.add("traits", array);

        File outDir = new File(runDir, "dumps");
        if (!outDir.isDirectory() && !outDir.mkdirs()) {
            throw new IOException("Cannot create output directory: " + outDir.getAbsolutePath());
        }
        File textureDir = new File(outDir, "textures");
        boolean exportTextures = FMLCommonHandler.instance().getSide().isClient();

        List<Reinforcement> reinforcements = collectReinforcements();
        root.addProperty("reinforcement_count", reinforcements.size());
        JsonArray reinforcementArray = new JsonArray();
        Set<String> written = new HashSet<String>();
        int textures = 0;
        for (Reinforcement reinforcement : reinforcements) {
            JsonObject item = new JsonObject();
            item.addProperty("id", reinforcement.id);
            item.addProperty("name", clean(reinforcement.name));
            item.addProperty("desc", clean(reinforcement.desc));
            if (reinforcement.sourceMod != null && !reinforcement.sourceMod.isEmpty()) {
                item.addProperty("source_mod", reinforcement.sourceMod);
            }
            JsonArray items = new JsonArray();
            for (String required : reinforcement.items) {
                items.add(required);
            }
            item.add("items", items);
            addCategories(item, reinforcement.categories);
            reinforcementArray.add(item);

            if (exportTextures) {
                for (String baseName : reinforcement.textureNames) {
                    if (!written.add(baseName)) {
                        continue;
                    }
                    ItemStack stack = reinforcement.textureStacks.get(baseName);
                    textures += TextureExporter.export(textureDir, stack, baseName);
                }
            }
        }
        root.add("reinforcements", reinforcementArray);

        File jsonFile = new File(outDir, "tic_traits.json");
        writeUtf8(jsonFile, GSON.toJson(root));

        Map<String, String> itemNames = new LinkedHashMap<String, String>();
        for (Reinforcement reinforcement : reinforcements) {
            for (String key : reinforcement.itemStacks.keySet()) {
                if (itemNames.containsKey(key)) {
                    continue;
                }
                ItemStack stack = reinforcement.itemStacks.get(key);
                String display = displayName(stack);
                itemNames.put(key, display.isEmpty() ? key : display);
            }
        }
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> entry : itemNames.entrySet()) {
            sb.append(entry.getKey()).append(" = ").append(entry.getValue()).append("\r\n");
        }
        File txtFile = new File(outDir, "tic_reinforcement_items.txt");
        writeUtf8(txtFile, sb.toString());

        return new TraitResult(array.size(), reinforcementArray.size(), textures, language, jsonFile, txtFile);
    }

    private static final class Reinforcement {
        String id;
        String name;
        String sourceMod;
        String desc;
        final Set<String> rawCategories = new LinkedHashSet<String>();
        final Set<String> categories = new LinkedHashSet<String>();
        final List<String> items = new ArrayList<String>();
        final List<String> textureNames = new ArrayList<String>();
        final Map<String, ItemStack> textureStacks = new HashMap<String, ItemStack>();
        final Map<String, ItemStack> itemStacks = new LinkedHashMap<String, ItemStack>();
    }

    @SuppressWarnings("unchecked")
    private static List<IModifier> collectModifiers() {
        List<IModifier> result = new ArrayList<IModifier>();
        try {
            Field field = TinkerRegistry.class.getDeclaredField("modifiers");
            field.setAccessible(true);
            Map<String, IModifier> registry = (Map<String, IModifier>) field.get(null);
            if (registry != null) {
                for (IModifier modifier : registry.values()) {
                    if (modifier != null) {
                        result.add(modifier);
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return result;
    }

    private static List<Reinforcement> collectReinforcements() {
        Map<String, Reinforcement> grouped = new LinkedHashMap<String, Reinforcement>();
        for (IModifier modifier : collectModifiers()) {
            if (isHidden(modifier)) {
                continue;
            }
            List<ItemStack> inputs = inputsOf(modifier);
            if (inputs.isEmpty()) {
                continue;
            }
            String id = baseId(modifier);
            if (id.isEmpty()) {
                continue;
            }
            boolean extraTrait = isExtraTrait(modifier, id);
            Reinforcement reinforcement = grouped.get(id);
            if (reinforcement == null) {
                reinforcement = new Reinforcement();
                reinforcement.id = id;
                if (id.equals(identifier(modifier)) && !extraTrait) {
                    reinforcement.name = callName(modifier);
                    reinforcement.desc = callDesc(modifier);
                } else {
                    String name = translate("modifier." + id + ".name");
                    String desc = translate("modifier." + id + ".desc");
                    if (name.isEmpty()) {
                        name = stripMaterial(callName(modifier));
                    }
                    if (desc.isEmpty()) {
                        desc = callDesc(modifier);
                    }
                    reinforcement.name = name;
                    reinforcement.desc = desc.replace("%s", "相应材料");
                }
                reinforcement.rawCategories.addAll(categoriesOf(modifier));
                reinforcement.sourceMod = sourceModId(modifier.getClass());
                grouped.put(id, reinforcement);
            }
            if (extraTrait) {
                continue;
            }
            for (ItemStack stack : inputs) {
                String key = itemKey(stack);
                if (key.isEmpty() || reinforcement.items.contains(key)) {
                    continue;
                }
                reinforcement.items.add(key);
                if (!reinforcement.itemStacks.containsKey(key)) {
                    reinforcement.itemStacks.put(key, stack);
                }
                String textureName = textureName(stack);
                if (!textureName.isEmpty() && !reinforcement.textureStacks.containsKey(textureName)) {
                    reinforcement.textureNames.add(textureName);
                    reinforcement.textureStacks.put(textureName, stack);
                }
            }
        }
        List<Reinforcement> result = new ArrayList<Reinforcement>(grouped.values());
        for (Reinforcement reinforcement : result) {
            reinforcement.categories.addAll(normalizeCategories(reinforcement.rawCategories));
            if (reinforcement.id.equals("extratrait")) {
                reinforcement.categories.clear();
                reinforcement.categories.add("universal");
            }
        }
        Collections.sort(result, new Comparator<Reinforcement>() {
            @Override
            public int compare(Reinforcement a, Reinforcement b) {
                return a.id.compareTo(b.id);
            }
        });
        return result;
    }

    private static final Map<String, String> JAR_MOD_IDS = new HashMap<String, String>();

    private static String sourceModId(Class<?> type) {
        try {
            String path = type.getName().replace('.', '/') + ".class";
            ClassLoader loader = type.getClassLoader() == null ? ClassLoader.getSystemClassLoader() : type.getClassLoader();
            java.net.URL url = loader.getResource(path);
            if (url == null) {
                return "";
            }
            String jarPath = jarFilePath(url);
            if (jarPath.isEmpty()) {
                return "";
            }
            String key = jarPath.toLowerCase(Locale.ROOT);
            String modId = JAR_MOD_IDS.get(key);
            if (modId == null) {
                modId = mcModId(new File(jarPath));
                JAR_MOD_IDS.put(key, modId);
            }
            return modId;
        } catch (Throwable t) {
            return "";
        }
    }

    private static String jarFilePath(java.net.URL url) {
        String value = url.toString();
        if (!value.contains(".jar")) {
            return "";
        }
        if (value.startsWith("jar:")) {
            value = value.substring(4);
        }
        if (value.startsWith("file:")) {
            value = value.substring(5);
        }
        int bang = value.indexOf("!/");
        if (bang >= 0) {
            value = value.substring(0, bang);
        }
        try {
            value = java.net.URLDecoder.decode(value, "UTF-8");
        } catch (Throwable ignored) {
        }
        value = value.replace('\\', '/');
        if (value.length() > 2 && value.charAt(0) == '/' && value.charAt(1) == ':') {
            value = value.substring(1);
        }
        return value;
    }

    private static String mcModId(File jarFile) {
        java.util.jar.JarFile jar = null;
        try {
            jar = new java.util.jar.JarFile(jarFile);
            java.util.jar.JarEntry entry = jar.getJarEntry("mcmod.info");
            if (entry == null) {
                return "";
            }
            java.io.InputStream in = jar.getInputStream(entry);
            ByteArrayOutputStream buffer = new ByteArrayOutputStream();
            byte[] chunk = new byte[4096];
            int read;
            while ((read = in.read(chunk)) >= 0) {
                buffer.write(chunk, 0, read);
            }
            in.close();
            com.google.gson.JsonElement element = new com.google.gson.JsonParser().parse(buffer.toString("UTF-8"));
            if (element.isJsonArray() && element.getAsJsonArray().size() > 0) {
                element = element.getAsJsonArray().get(0);
            }
            if (element.isJsonObject() && element.getAsJsonObject().has("modid")) {
                return element.getAsJsonObject().get("modid").getAsString();
            }
            return "";
        } catch (Throwable t) {
            return "";
        } finally {
            if (jar != null) {
                try {
                    jar.close();
                } catch (Throwable ignored) {
                }
            }
        }
    }

    private static void addCategories(JsonObject item, Set<String> categories) {
        if (categories == null || categories.isEmpty()) {
            return;
        }
        JsonArray array = new JsonArray();
        for (String category : CATEGORY_ORDER) {
            if (categories.contains(category)) {
                array.add(category);
            }
        }
        for (String category : categories) {
            boolean known = false;
            for (String ordered : CATEGORY_ORDER) {
                if (ordered.equals(category)) {
                    known = true;
                    break;
                }
            }
            if (!known) {
                array.add(category);
            }
        }
        if (array.size() > 0) {
            item.add("categories", array);
        }
    }

    private static Set<String> categoriesOf(IModifier modifier) {
        Set<String> restricted = new LinkedHashSet<String>();
        boolean hasCategoryAspect = false;
        for (Object aspect : aspectsOf(modifier)) {
            if (aspect == null || !(aspect instanceof ModifierAspect.CategoryAspect)) {
                continue;
            }
            hasCategoryAspect = true;
            for (Object category : categoryField(aspect)) {
                String label = labelForCategory(category);
                if (label != null) {
                    restricted.add(label);
                }
            }
        }
        Set<String> out = new LinkedHashSet<String>();
        if (hasCategoryAspect) {
            out.addAll(restricted);
        } else {
            for (Object[] representative : representativeStacks()) {
                if (canApplyCustom(modifier, (ItemStack) representative[0])) {
                    out.add((String) representative[1]);
                }
            }
        }
        if (out.isEmpty()) {
            out.add("tool");
        }
        return out;
    }

    private static Object[] aspectsOf(IModifier modifier) {
        try {
            for (Class<?> type = modifier.getClass(); type != null && type != Object.class; type = type.getSuperclass()) {
                for (Field candidate : type.getDeclaredFields()) {
                    if (!candidate.getName().equals("aspects")) {
                        continue;
                    }
                    candidate.setAccessible(true);
                    Object value = candidate.get(modifier);
                    if (value instanceof List) {
                        return ((List<?>) value).toArray();
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return new Object[0];
    }

    private static Object[] categoryField(Object aspect) {
        try {
            Field field = aspect.getClass().getDeclaredField("category");
            field.setAccessible(true);
            Object value = field.get(aspect);
            if (value instanceof Object[]) {
                return (Object[]) value;
            }
        } catch (Throwable ignored) {
        }
        return new Object[0];
    }

    private static String labelForCategory(Object category) {
        if (category == null) {
            return null;
        }
        try {
            Field field = category.getClass().getField("name");
            String name = String.valueOf(field.get(category)).toLowerCase(Locale.ROOT);
            if (name.contains("armor")) {
                return "armor";
            }
            if (name.equals("launcher")) {
                return "bow";
            }
            if (name.equals("projectile")) {
                return "arrow";
            }
            return "tool";
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static List<Object[]> representativeStacks() {
        List<Object[]> out = new ArrayList<Object[]>();
        Map<String, ItemStack> perCategory = new LinkedHashMap<String, ItemStack>();
        try {
            for (ToolCore tool : TinkerRegistry.getTools()) {
                String category;
                String className = tool.getClass().getName().toLowerCase(Locale.ROOT);
                if (tool instanceof BowCore) {
                    category = "bow";
                } else if (tool instanceof ProjectileCore) {
                    category = "arrow";
                } else if (className.contains("armor")) {
                    category = "armor";
                } else {
                    category = "tool";
                }
                if (perCategory.containsKey(category)) {
                    continue;
                }
                try {
                    ItemStack stack = new ItemStack(tool);
                    if (stack != null && !stack.isEmpty()) {
                        perCategory.put(category, stack);
                    }
                } catch (Throwable ignored) {
                }
            }
        } catch (Throwable ignored) {
        }
        for (Map.Entry<String, ItemStack> entry : perCategory.entrySet()) {
            out.add(new Object[]{entry.getValue(), entry.getKey()});
        }
        return out;
    }

    private static Set<String> normalizeCategories(Set<String> applied) {
        Set<String> available = new LinkedHashSet<String>();
        for (Object[] representative : representativeStacks()) {
            available.add((String) representative[1]);
        }
        if (applied.contains("tool") && applied.size() >= available.size()) {
            return universalCategory();
        }
        if (applied.size() == 1 && applied.contains("tool")) {
            return new LinkedHashSet<String>();
        }
        return applied;
    }

    private static boolean canApplyCustom(IModifier modifier, ItemStack stack) {
        try {
            for (Class<?> type = modifier.getClass(); type != null && type != Object.class; type = type.getSuperclass()) {
                for (Method method : type.getDeclaredMethods()) {
                    if (!method.getName().equals("canApplyCustom") || method.getParameterTypes().length != 1) {
                        continue;
                    }
                    String declaring = method.getDeclaringClass().getSimpleName();
                    if (declaring.equals("Modifier") || declaring.equals("ModifierTrait") || declaring.equals("AbstractTrait")) {
                        return false;
                    }
                    method.setAccessible(true);
                    Object result = method.invoke(modifier, stack);
                    return Boolean.TRUE.equals(result);
                }
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    private static Map<String, Set<String>> buildTraitCategories() {
        Map<String, Set<String>> out = new HashMap<String, Set<String>>();
        for (ITrait trait : collectTraits()) {
            if (trait == null) {
                continue;
            }
            String id = identifier(trait);
            if (id.isEmpty()) {
                continue;
            }
            Set<String> categories = implementationCategories(trait);
            categories = normalizeTraitCategories(categories);
            if (!categories.isEmpty()) {
                out.put(id, categories);
            }
        }
        return out;
    }

    private static Set<String> normalizeTraitCategories(Set<String> applied) {
        if (applied.contains("tool") && applied.size() >= CATEGORY_COUNT) {
            return universalCategory();
        }
        if (applied.size() == 1 && applied.contains("tool")) {
            return new LinkedHashSet<String>();
        }
        return applied;
    }

    private static Set<String> universalCategory() {
        Set<String> out = new LinkedHashSet<String>();
        out.add("universal");
        return out;
    }

    private static final Map<Class<?>, String> CLASS_TEXT = new java.util.WeakHashMap<Class<?>, String>();

    private static Set<String> implementationCategories(ITrait trait) {
        String builder = builderCategory(trait.getClass());
        if (builder != null) {
            Set<String> single = new LinkedHashSet<String>();
            single.add(builder);
            return single;
        }
        Set<String> categories = new LinkedHashSet<String>(methodSourceCategories(trait.getClass()));
        if (categories.isEmpty()) {
            categories.addAll(fieldCategories(trait));
        }
        Set<String> refs = ClassReferenceScanner.scan(trait.getClass());
        if (hasAny(refs, "ToolNBT", "HeadNBT", "HandleNBT", "ExtraNBT")) {
            categories.add("tool");
        }
        if (hasAny(refs, "ProjectileLauncherNBT", "BowNBT", "BowMaterialStats", "BowStringMaterialStats",
                "LAUNCHER", "OnBowShoot", "BowCore", "LongBow", "ShortBow", "CrossBow", "BowStringNBT")) {
            categories.add("bow");
        }
        if (hasAny(refs, "ProjectileNBT", "ProjectileCore", "EntityProjectileBase", "ProjectileEvent",
                "ArrowShaftMaterialStats", "FletchlingMaterialStats", "ProjectileMaterialStats")) {
            categories.add("arrow");
        }
        if (hasAny(refs, "ArmorCore", "ArmorStats", "IArmorTrait", "ArmorTrait")) {
            categories.add("armor");
        }
        Set<String> names = new LinkedHashSet<String>();
        collectClassNames(trait.getClass(), names);
        boolean armor = false;
        boolean projectile = false;
        boolean toolTrait = false;
        boolean bowTrait = false;
        for (String name : names) {
            String lower = name.toLowerCase(Locale.ROOT);
            if (lower.contains("armor")) {
                armor = true;
            }
            if (lower.contains("projectile") || lower.contains("projtrait")) {
                projectile = true;
            }
            if (lower.contains("tooltrait") || lower.contains("traittool")) {
                toolTrait = true;
            }
            if (lower.contains("bowtrait") || lower.contains("traitbow")) {
                bowTrait = true;
            }
        }
        if (armor) {
            categories.add("armor");
        }
        if (projectile) {
            categories.add("arrow");
        }
        if (toolTrait) {
            categories.add("tool");
        }
        if (bowTrait) {
            categories.add("bow");
        }
        if (hasProjectileEventCallback(trait)) {
            categories.add("arrow");
        }
        if (hasBowEventCallback(trait)) {
            categories.add("bow");
        }
        boolean otherCategory = categories.contains("armor") || categories.contains("bow") || categories.contains("arrow");
        if (hasStrongToolCallbacks(trait) || (!otherCategory && hasHitCallbacks(trait))) {
            categories.add("tool");
        }
        if (categories.isEmpty()) {
            categories.add("tool");
        }
        return categories;
    }

    private static Set<String> methodSourceCategories(Class<?> type) {
        Set<String> out = new LinkedHashSet<String>();
        try {
            for (Method method : type.getDeclaredMethods()) {
                if (method.isSynthetic() || method.isBridge()) {
                    continue;
                }
                String source = declaringAncestorName(type, method);
                if (source == null) {
                    continue;
                }
                String lower = source.toLowerCase(Locale.ROOT);
                if (lower.contains("armortrait")) {
                    out.add("armor");
                } else if (lower.contains("projtrait") || lower.contains("projectiletrait") || lower.contains("arrowtrait")) {
                    out.add("arrow");
                } else if (lower.contains("bowtrait")) {
                    out.add("bow");
                } else if (lower.contains("tooltrait") || lower.contains("traittool")) {
                    out.add("tool");
                }
            }
        } catch (Throwable ignored) {
        }
        return out;
    }

    private static String declaringAncestorName(Class<?> type, Method method) {
        for (Class<?> ancestor = type.getSuperclass(); ancestor != null && ancestor != Object.class; ancestor = ancestor.getSuperclass()) {
            try {
                ancestor.getDeclaredMethod(method.getName(), method.getParameterTypes());
                return ancestor.getSimpleName();
            } catch (NoSuchMethodException ignored) {
            }
        }
        return interfaceDeclarerName(type.getInterfaces(), method);
    }

    private static String interfaceDeclarerName(Class<?>[] interfaces, Method method) {
        for (Class<?> iface : interfaces) {
            try {
                iface.getDeclaredMethod(method.getName(), method.getParameterTypes());
                return iface.getSimpleName();
            } catch (NoSuchMethodException ignored) {
            }
            String nested = interfaceDeclarerName(iface.getInterfaces(), method);
            if (nested != null) {
                return nested;
            }
        }
        return null;
    }


    private static boolean hasAny(Set<String> refs, String... names) {
        for (String ref : refs) {
            for (String name : names) {
                if (ref.contains(name)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static String builderCategory(Class<?> type) {
        Set<String> names = new LinkedHashSet<String>();
        collectClassNames(type, names);
        for (String name : names) {
            String label = labelForBuilderName(name.toLowerCase(Locale.ROOT));
            if (label != null) {
                return label;
            }
        }
        String text = classText(type);
        if (text != null) {
            return labelForBuilderName(text.toLowerCase(Locale.ROOT));
        }
        return null;
    }

    private static String labelForBuilderName(String lower) {
        if (lower.contains("armortraitbuilder")) {
            return "armor";
        }
        if (lower.contains("bowtraitbuilder")) {
            return "bow";
        }
        if (lower.contains("projtraitbuilder") || lower.contains("projectiletraitbuilder")) {
            return "arrow";
        }
        if (lower.contains("tooltraitbuilder")) {
            return "tool";
        }
        return null;
    }

    private static Set<String> fieldCategories(ITrait trait) {
        Set<String> out = new LinkedHashSet<String>();
        try {
            for (Class<?> type = trait.getClass(); type != null && type != Object.class; type = type.getSuperclass()) {
                for (Field field : type.getDeclaredFields()) {
                    String name = field.getName().toLowerCase(Locale.ROOT);
                    if (!name.contains("kind") && !name.contains("type") && !name.contains("categor")) {
                        continue;
                    }
                    field.setAccessible(true);
                    Object value = field.get(trait);
                    collectFieldLabels(value, out);
                }
            }
        } catch (Throwable ignored) {
        }
        return out;
    }

    private static void collectFieldLabels(Object value, Set<String> out) {
        if (value == null) {
            return;
        }
        if (value instanceof Iterable) {
            for (Object item : (Iterable<?>) value) {
                collectFieldLabels(item, out);
            }
            return;
        }
        if (value instanceof Object[]) {
            for (Object item : (Object[]) value) {
                collectFieldLabels(item, out);
            }
            return;
        }
        if (value instanceof java.util.Map) {
            for (Object item : ((java.util.Map<?, ?>) value).keySet()) {
                collectFieldLabels(item, out);
            }
            return;
        }
        String text = null;
        if (value instanceof Enum) {
            text = ((Enum<?>) value).name();
        } else if (value.getClass().getName().contains("Category")) {
            try {
                Field nameField = value.getClass().getField("name");
                text = String.valueOf(nameField.get(value));
            } catch (Throwable ignored) {
            }
        }
        if (text == null) {
            text = String.valueOf(value);
        }
        String lower = text.toLowerCase(Locale.ROOT);
        if (lower.contains("armor")) {
            out.add("armor");
        } else if (lower.equals("bow") || lower.equals("launcher")) {
            out.add("bow");
        } else if (lower.equals("arrow") || lower.equals("projectile") || lower.equals("proj")) {
            out.add("arrow");
        } else if (lower.equals("tool") || lower.equals("weapon") || lower.equals("melee") || lower.equals("harvest")) {
            out.add("tool");
        }
    }

    private static void collectClassNames(Class<?> type, Set<String> names) {
        if (type == null || type == Object.class) {
            return;
        }
        names.add(type.getSimpleName());
        for (Class<?> iface : type.getInterfaces()) {
            collectClassNames(iface, names);
        }
        collectClassNames(type.getSuperclass(), names);
    }

    private static boolean hasStrongToolCallbacks(ITrait trait) {
        try {
            for (Method method : trait.getClass().getDeclaredMethods()) {
                String name = method.getName();
                if (name.equals("miningSpeed") || name.equals("afterBlockBreak")
                        || name.equals("onBlockStartBreak") || name.equals("onBlockRightClick")
                        || name.equals("onLeftClickEntity") || name.equals("onEntitySwing")) {
                    return true;
                }
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    private static boolean hasHitCallbacks(ITrait trait) {
        try {
            for (Method method : trait.getClass().getDeclaredMethods()) {
                String name = method.getName();
                if (name.equals("onHit") || name.equals("afterHit")) {
                    return true;
                }
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    private static boolean hasProjectileEventCallback(Object trait) {
        try {
            for (Class<?> type = trait.getClass(); type != null && type != Object.class; type = type.getSuperclass()) {
                for (Method method : type.getDeclaredMethods()) {
                    for (Class<?> parameter : method.getParameterTypes()) {
                        String name = parameter.getName();
                        if (name.contains("ProjectileEvent") || name.contains("ProjectileImpactEvent")) {
                            return true;
                        }
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    private static boolean hasBowEventCallback(Object trait) {
        try {
            for (Class<?> type = trait.getClass(); type != null && type != Object.class; type = type.getSuperclass()) {
                for (Method method : type.getDeclaredMethods()) {
                    for (Class<?> parameter : method.getParameterTypes()) {
                        if (parameter.getSimpleName().contains("OnBowShoot")) {
                            return true;
                        }
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    private static String classText(Class<?> type) {
        if (type == null) {
            return null;
        }
        synchronized (CLASS_TEXT) {
            if (CLASS_TEXT.containsKey(type)) {
                return CLASS_TEXT.get(type);
            }
        }
        String text = null;
        try {
            String path = type.getName().replace('.', '/') + ".class";
            InputStream in = type.getClassLoader().getResourceAsStream(path);
            if (in != null) {
                ByteArrayOutputStream buffer = new ByteArrayOutputStream();
                byte[] chunk = new byte[4096];
                int read;
                while ((read = in.read(chunk)) >= 0) {
                    buffer.write(chunk, 0, read);
                }
                in.close();
                text = new String(buffer.toByteArray(), StandardCharsets.ISO_8859_1);
            }
        } catch (Throwable ignored) {
        }
        synchronized (CLASS_TEXT) {
            CLASS_TEXT.put(type, text);
        }
        return text;
    }

    private static boolean isExtraTrait(IModifier modifier, String id) {
        if (id.contains("extratrait")) {
            return true;
        }
        return callName(modifier).contains("刻印");
    }

    private static String stripMaterial(String name) {
        if (name == null) {
            return "";
        }
        int index = name.indexOf(" (");
        return index > 0 ? name.substring(0, index) : name;
    }

    private static boolean isHidden(IModifier modifier) {
        try {
            return modifier.isHidden();
        } catch (Throwable t) {
            return false;
        }
    }

    private static String baseId(IModifier modifier) {
        String id = clean(identifier(modifier));
        if (id.startsWith("fortify")) {
            return "fortify";
        }
        if (isExtraTrait(modifier, id)) {
            return "extratrait";
        }
        return id;
    }

    @SuppressWarnings("unchecked")
    private static List<ItemStack> inputsOf(IModifier modifier) {
        List<ItemStack> result = new ArrayList<ItemStack>();
        try {
            Object registry = modifier;
            for (Class<?> type = modifier.getClass(); type != null && type != Object.class; type = type.getSuperclass()) {
                Field field = null;
                for (Field candidate : type.getDeclaredFields()) {
                    if (candidate.getType().equals(java.util.PriorityQueue.class)) {
                        field = candidate;
                        break;
                    }
                }
                if (field == null) {
                    continue;
                }
                field.setAccessible(true);
                Object value = field.get(registry);
                if (!(value instanceof java.util.PriorityQueue)) {
                    continue;
                }
                for (Object element : (java.util.PriorityQueue<?>) value) {
                    if (!(element instanceof RecipeMatch)) {
                        continue;
                    }
                    List<ItemStack> inputs = ((RecipeMatch) element).getInputs();
                    if (inputs == null) {
                        continue;
                    }
                    for (ItemStack stack : inputs) {
                        if (stack != null && !stack.isEmpty()) {
                            result.add(stack);
                        }
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return result;
    }

    private static String translate(String key) {
        try {
            return slimeknights.tconstruct.library.Util.translate(key);
        } catch (Throwable t) {
            return "";
        }
    }

    private static String itemKey(ItemStack stack) {
        String name = itemId(stack);
        if (name.isEmpty()) {
            return "";
        }
        int meta = itemMeta(stack);
        return meta == 0 ? name : name + ":" + meta;
    }

    private static String textureName(ItemStack stack) {
        String name = itemId(stack);
        if (name.isEmpty()) {
            return "";
        }
        return name.replace(':', '_');
    }

    @SuppressWarnings("unchecked")
    private static List<ITrait> collectTraits() {
        List<ITrait> result = new ArrayList<ITrait>();
        try {
            Field field = TinkerRegistry.class.getDeclaredField("traits");
            field.setAccessible(true);
            Map<String, ITrait> registry = (Map<String, ITrait>) field.get(null);
            if (registry != null) {
                for (ITrait trait : registry.values()) {
                    if (trait != null) {
                        result.add(trait);
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        if (!result.isEmpty()) {
            return result;
        }
        try {
            Collection<Material> materials = TinkerRegistry.getAllMaterials();
            if (materials != null) {
                for (Material material : materials) {
                    if (material == null) {
                        continue;
                    }
                    for (ITrait trait : material.getAllTraits()) {
                        if (trait != null && !result.contains(trait)) {
                            result.add(trait);
                        }
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return result;
    }

    private static String identifier(ITrait trait) {
        try {
            String id = trait.getIdentifier();
            return id == null ? "" : id;
        } catch (Throwable t) {
            return "";
        }
    }

    private static String identifier(IModifier modifier) {
        try {
            String id = modifier.getIdentifier();
            return id == null ? "" : id;
        } catch (Throwable t) {
            return "";
        }
    }

    private static String callName(ITrait trait) {
        try {
            return trait.getLocalizedName();
        } catch (Throwable t) {
            return "";
        }
    }

    private static String callDesc(ITrait trait) {
        try {
            return trait.getLocalizedDesc();
        } catch (Throwable t) {
            return "";
        }
    }

    private static String callName(IModifier modifier) {
        try {
            return modifier.getLocalizedName();
        } catch (Throwable t) {
            return "";
        }
    }

    private static String callDesc(IModifier modifier) {
        try {
            return modifier.getLocalizedDesc();
        } catch (Throwable t) {
            return "";
        }
    }

    private static String itemId(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return "";
        }
        try {
            ResourceLocation name = stack.getItem().getRegistryName();
            return name == null ? "" : name.toString();
        } catch (Throwable t) {
            return "";
        }
    }

    private static int itemMeta(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return 0;
        }
        try {
            return stack.getMetadata();
        } catch (Throwable t) {
            return 0;
        }
    }

    private static String displayName(ItemStack stack) {
        try {
            if (stack == null || stack.isEmpty()) {
                return "";
            }
            return clean(stack.getDisplayName());
        } catch (Throwable t) {
            return "";
        }
    }

    private static String str(String value) {
        return value == null ? "" : value;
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

    private static void writeUtf8(File file, String content) throws IOException {
        Writer writer = new OutputStreamWriter(new FileOutputStream(file), StandardCharsets.UTF_8);
        try {
            writer.write(content);
        } finally {
            writer.close();
        }
    }
}
