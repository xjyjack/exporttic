package exporttic;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.block.model.IBakedModel;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.IResource;
import net.minecraft.client.resources.IResourceManager;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.ResourceLocation;
import slimeknights.tconstruct.library.TinkerRegistry;
import slimeknights.tconstruct.library.client.CustomTextureCreator;
import slimeknights.tconstruct.library.materials.Material;
import slimeknights.tconstruct.library.tinkering.IMaterialItem;
import slimeknights.tconstruct.library.tinkering.PartMaterialType;
import slimeknights.tconstruct.library.tools.IToolPart;
import slimeknights.tconstruct.library.tools.ToolCore;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class TextureExporter {

    private TextureExporter() {
    }

    public static int export(File dir, Material material) {
        if (material == null) {
            return 0;
        }
        ItemStack stack = uniquePartStack(material);
        if (stack == null || stack.isEmpty()) {
            stack = material.getRepresentativeItem();
        }
        String baseName = material.getIdentifier();

        UniqueMaterialInfo unique = uniqueMaterialInfo(material);
        if (unique != null) {
            // Prefer the sprite used when the special part is rendered as an item,
            // i.e. the runtime equivalent of assets/tconstruct/textures/items/parts.
            // If the material has no part-level override, fall back to the tool-layer
            // sprite from the rendered tool (e.g. katana handle or pickaxe head).
            TextureAtlasSprite sprite = uniquePartSprite(material, unique);
            if (sprite == null) {
                sprite = uniqueAtlasSprite(material, unique, true);
            }
            if (sprite == null) {
                sprite = uniqueToolSprite(material, unique);
            }
            if (sprite == null) {
                sprite = uniqueAtlasSprite(material, unique, false);
            }
            if (sprite != null) {
                int written = writeSprite(dir, sprite, baseName);
                if (written > 0) {
                    if (ExportTic.logger != null) {
                        ExportTic.logger.debug("[exporttic] unique sprite for " + baseName
                                + ": " + sprite.getIconName() + " frames=" + sprite.getFrameCount());
                    }
                    return written;
                }
            }
            // Never fall back to a tinted generic part for a unique material.
            deleteStale(dir, sanitize(baseName));
            return 0;
        }

        boolean partItem = stack != null && !stack.isEmpty()
                && stack.getItem() instanceof IMaterialItem;

        // Use what the game actually bakes for this exact ItemStack: override-resolved
        // model sprite plus the quad vertex color. Items with their own colored texture
        // bake to white, while TiC material parts bake to materialTextColor.
        BakedAppearance appearance = bakedAppearance(stack);
        int color = appearance == null ? 0xFFFFFF : appearance.color;
        if (color == 0xFFFFFF && partItem) {
            try {
                slimeknights.tconstruct.library.client.MaterialRenderInfo info = material.renderInfo;
                if (info == null || info.useVertexColoring()) {
                    color = material.materialTextColor;
                }
            } catch (Throwable ignored) {
                color = material.materialTextColor;
            }
        }

        TextureAtlasSprite sprite = appearance == null ? null : appearance.sprite;
        if (partItem) {
            TextureAtlasSprite rendered = renderedSprite(material, stack);
            if (rendered != null && (sprite == null || spriteContainsId(rendered, baseName))) {
                sprite = rendered;
            }
        }
        if (sprite != null) {
            int written = writeSprite(dir, sprite, baseName, color);
            if (written > 0) {
                if (ExportTic.logger != null) {
                    ExportTic.logger.debug("[exporttic] baked sprite for " + baseName
                            + ": " + sprite.getIconName() + " frames=" + sprite.getFrameCount()
                            + " color=" + Integer.toHexString(color));
                }
                return written;
            }
        }
        return export(dir, stack, baseName, color);
    }

    private static BakedAppearance bakedAppearance(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return null;
        }
        try {
            IBakedModel model = Minecraft.getMinecraft().getRenderItem()
                    .getItemModelWithOverrides(stack, null, null);
            if (model == null) {
                return null;
            }
            List<BakedQuad> quads = model.getQuads(null, null, 0L);
            if (quads == null || quads.isEmpty()) {
                quads = new ArrayList<BakedQuad>();
                for (EnumFacing facing : EnumFacing.values()) {
                    List<BakedQuad> side = model.getQuads(null, facing, 0L);
                    if (side != null) {
                        quads.addAll(side);
                    }
                }
            }
            TextureAtlasSprite sprite = null;
            int color = 0xFFFFFF;
            if (quads != null) {
                for (BakedQuad quad : quads) {
                    if (quad == null) {
                        continue;
                    }
                    if (sprite == null && usable(quad.getSprite())) {
                        sprite = quad.getSprite();
                    }
                    color = multiplyColors(color, bakedQuadColor(quad));
                }
            }
            if (sprite == null && usable(model.getParticleTexture())) {
                sprite = model.getParticleTexture();
            }
            if (sprite == null) {
                return null;
            }
            int itemColor = Minecraft.getMinecraft().getItemColors().colorMultiplier(stack, 0);
            if (itemColor != 0) {
                color = multiplyColors(color, itemColor);
            }
            return new BakedAppearance(sprite, color);
        } catch (Throwable t) {
            return null;
        }
    }

    /** Reads the RGBA color baked into an ITEM-format BakedQuad (COLOR_4F at ints 3..6). */
    private static int bakedQuadColor(BakedQuad quad) {
        try {
            int[] data = quad.getVertexData();
            if (data == null || data.length < 7) {
                return 0xFFFFFF;
            }
            float r = Float.intBitsToFloat(data[3]);
            float g = Float.intBitsToFloat(data[4]);
            float b = Float.intBitsToFloat(data[5]);
            float a = Float.intBitsToFloat(data[6]);
            if (Float.isNaN(r) || Float.isNaN(g) || Float.isNaN(b) || Float.isNaN(a)
                    || r < 0f || g < 0f || b < 0f || a < 0f || r > 1f || g > 1f || b > 1f || a > 1f) {
                return 0xFFFFFF;
            }
            int ri = Math.round(r * 255f);
            int gi = Math.round(g * 255f);
            int bi = Math.round(b * 255f);
            int ai = Math.round(a * 255f);
            if (ai <= 0) {
                ai = 255;
            }
            return (ai << 24) | (ri << 16) | (gi << 8) | bi;
        } catch (Throwable t) {
            return 0xFFFFFF;
        }
    }

    private static int multiplyColors(int first, int second) {
        int a = (((first >>> 24) & 0xFF) * ((second >>> 24) & 0xFF)) / 255;
        int r = (((first >> 16) & 0xFF) * ((second >> 16) & 0xFF)) / 255;
        int g = (((first >> 8) & 0xFF) * ((second >> 8) & 0xFF)) / 255;
        int b = ((first & 0xFF) * (second & 0xFF)) / 255;
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    private static final class BakedAppearance {
        private final TextureAtlasSprite sprite;
        private final int color;

        private BakedAppearance(TextureAtlasSprite sprite, int color) {
            this.sprite = sprite;
            this.color = color;
        }
    }

    /**
     * Picks the sprite TiC actually baked for this material/part combination.
     * CustomTextureCreator.sprites is the map the game itself uses when rendering
     * material items, so this covers unique part textures (e.g. Moretcon) without
     * reading mod resources directly or guessing a tint.
     */
    private static TextureAtlasSprite renderedSprite(Material material, ItemStack stack) {
        try {
            Map<String, Map<String, TextureAtlasSprite>> sprites = CustomTextureCreator.sprites;
            String id = material.getIdentifier();
            if (id == null || id.isEmpty()) {
                return null;
            }

            String icon = iconName(stack);
            String base = null;
            if (sprites != null && icon != null && sprites.containsKey(icon)) {
                base = icon;
            }
            if (sprites != null && base == null) {
                ResourceLocation location = baseTexture(stack);
                if (location != null && sprites.containsKey(location.toString())) {
                    base = location.toString();
                }
            }

            TextureAtlasSprite sprite = null;
            Map<String, TextureAtlasSprite> byMaterial = base == null || sprites == null
                    ? null : sprites.get(base);
            if (byMaterial != null) {
                sprite = byMaterial.get(id);
            }
            if (sprite == null && sprites != null) {
                for (Map.Entry<String, Map<String, TextureAtlasSprite>> entry : sprites.entrySet()) {
                    Map<String, TextureAtlasSprite> map = entry.getValue();
                    if (map == null) {
                        continue;
                    }
                    TextureAtlasSprite candidate = map.get(id);
                    if (candidate == null) {
                        continue;
                    }
                    if (base != null && base.equals(entry.getKey())) {
                        sprite = candidate;
                        break;
                    }
                    if (sprite == null) {
                        sprite = candidate;
                    }
                }
            }

            // Some render-info implementations (e.g. TConEvo's maybe_block / bright
            // starmetal shard) create a generated atlas sprite but may not be present in
            // CustomTextureCreator.sprites at the moment the command runs. Look up the
            // deterministic generated atlas name directly before falling back to raw PNG.
            if (!usable(sprite) || !isRenderedMaterialSprite(material, base, sprite)) {
                sprite = generatedAtlasSprite(id, base, icon);
            }
            if (!usable(sprite) || !isRenderedMaterialSprite(material, base, sprite)) {
                return null;
            }
            return sprite;
        } catch (Throwable t) {
            return null;
        }
    }

    private static TextureAtlasSprite generatedAtlasSprite(String materialId, String base, String icon) {
        String[] bases = {base, icon};
        for (String candidateBase : bases) {
            if (candidateBase == null || candidateBase.isEmpty()) {
                continue;
            }
            TextureAtlasSprite candidate = atlasSprite(candidateBase + "_" + materialId);
            if (usable(candidate) && candidate.getIconName() != null
                    && candidate.getIconName().contains(materialId)) {
                return candidate;
            }
        }
        return null;
    }

    private static TextureAtlasSprite atlasSprite(String name) {
        try {
            return Minecraft.getMinecraft().getTextureMapBlocks().getTextureExtry(name);
        } catch (Throwable t) {
            return null;
        }
    }

    private static UniqueMaterialInfo uniqueMaterialInfo(Material material) {
        if (!isUniqueMaterial(material)) {
            return null;
        }
        UniqueMaterialInfo info = new UniqueMaterialInfo();
        info.partStack = uniquePartStack(material);
        info.toolResLoc = callString(material, "getToolResLoc");
        info.partResLoc = callString(material, "getPartResLoc");
        return info;
    }

    /** Detects Moretcon's UniqueMaterial without adding a compile-time dependency on Moretcon. */
    private static boolean isUniqueMaterial(Material material) {
        if (material == null) {
            return false;
        }
        for (Class<?> type = material.getClass(); type != null; type = type.getSuperclass()) {
            if ("com.existingeevee.moretcon.materials.UniqueMaterial".equals(type.getName())) {
                return true;
            }
        }
        return false;
    }

    private static String callString(Material material, String methodName) {
        try {
            Object value = material.getClass().getMethod(methodName).invoke(material);
            return value instanceof String ? (String) value : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    /**
     * Builds the same render stack that Moretcon puts into the material book:
     * the unique material in its matching tool component, iron everywhere else.
     */
    private static ItemStack uniqueToolStack(Material material, UniqueMaterialInfo info) {
        if (info == null || info.toolResLoc == null || info.toolResLoc.isEmpty()) {
            return null;
        }
        ToolCore tool = findTool(info.toolResLoc);
        if (tool == null) {
            return null;
        }

        List<PartMaterialType> components = tool.getRequiredComponents();
        if (components == null || components.isEmpty()) {
            return null;
        }
        Material filler = TinkerRegistry.getMaterial("iron");
        if (filler == null) {
            filler = material;
        }

        List<Material> materials = new ArrayList<Material>();
        int uniqueIndex = -1;
        for (PartMaterialType component : components) {
            if (uniqueIndex < 0 && matchesUniqueComponent(component, info)) {
                uniqueIndex = materials.size();
            }
            materials.add(filler);
        }
        if (uniqueIndex < 0) {
            uniqueIndex = 0;
        }
        materials.set(uniqueIndex, material);

        try {
            ItemStack renderStack = tool.buildItemForRendering(materials);
            if (renderStack != null && !renderStack.isEmpty()) {
                return renderStack;
            }
        } catch (Throwable ignored) {
        }
        try {
            ItemStack built = tool.buildItem(materials);
            if (built != null && !built.isEmpty()) {
                return built;
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static ToolCore findTool(String toolResLoc) {
        try {
            for (ToolCore tool : TinkerRegistry.getTools()) {
                ResourceLocation name = tool == null ? null : tool.getRegistryName();
                if (name != null && toolResLoc.equals(name.toString())) {
                    return tool;
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static boolean matchesUniqueComponent(PartMaterialType component, UniqueMaterialInfo info) {
        if (component == null) {
            return false;
        }
        try {
            Set<IToolPart> parts = component.getPossibleParts();
            if (parts == null) {
                return false;
            }
            for (IToolPart part : parts) {
                if (part == null) {
                    continue;
                }
                if (info.partStack != null && !info.partStack.isEmpty()
                        && part instanceof Item && part == info.partStack.getItem()) {
                    return true;
                }
                if (part instanceof Item) {
                    ResourceLocation name = ((Item) part).getRegistryName();
                    if (name != null && name.toString().equals(info.partResLoc)) {
                        return true;
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    /** Reads the sprite used when the special part itself is rendered as an item. */
    private static TextureAtlasSprite uniquePartSprite(Material material, UniqueMaterialInfo info) {
        if (info == null || info.partStack == null || info.partStack.isEmpty()) {
            return null;
        }
        try {
            IBakedModel model = Minecraft.getMinecraft().getRenderItem()
                    .getItemModelWithOverrides(info.partStack, null, null);
            if (model == null) {
                return null;
            }
            TextureAtlasSprite best = null;
            int bestScore = Integer.MIN_VALUE;
            for (TextureAtlasSprite sprite : modelSprites(model)) {
                int score = uniqueSpriteScore(sprite, material, info, true);
                if (score > bestScore) {
                    bestScore = score;
                    best = sprite;
                }
            }
            return bestScore >= 0 ? best : null;
        } catch (Throwable t) {
            return null;
        }
    }

    /** Reads the sprite from the final override-resolved tool model rendered in-game. */
    private static TextureAtlasSprite uniqueToolSprite(Material material, UniqueMaterialInfo info) {
        ItemStack toolStack = uniqueToolStack(material, info);
        if (toolStack == null) {
            return null;
        }
        try {
            IBakedModel model = Minecraft.getMinecraft().getRenderItem()
                    .getItemModelWithOverrides(toolStack, null, null);
            if (model == null) {
                return null;
            }
            TextureAtlasSprite best = null;
            int bestScore = Integer.MIN_VALUE;
            for (TextureAtlasSprite sprite : modelSprites(model)) {
                int score = uniqueSpriteScore(sprite, material, info, false);
                if (score > bestScore) {
                    bestScore = score;
                    best = sprite;
                }
            }
            return bestScore >= 0 ? best : null;
        } catch (Throwable t) {
            return null;
        }
    }

    private static Set<TextureAtlasSprite> modelSprites(IBakedModel model) {
        Set<TextureAtlasSprite> out = new LinkedHashSet<TextureAtlasSprite>();
        if (model == null) {
            return out;
        }
        addQuads(out, model.getQuads(null, null, 0L));
        for (EnumFacing facing : EnumFacing.values()) {
            addQuads(out, model.getQuads(null, facing, 0L));
        }
        TextureAtlasSprite particle = model.getParticleTexture();
        if (usable(particle)) {
            out.add(particle);
        }
        return out;
    }

    private static void addQuads(Set<TextureAtlasSprite> out, List<BakedQuad> quads) {
        if (quads == null) {
            return;
        }
        for (BakedQuad quad : quads) {
            if (quad != null && usable(quad.getSprite())) {
                out.add(quad.getSprite());
            }
        }
    }

    /**
     * Fallback that still uses TiC's generated atlas. When preferPart is true it chooses
     * the standalone part base (e.g. tconstruct:items/parts/tough_tool_rod); otherwise it
     * chooses the tool-layer base (e.g. plustic:items/katana/handle).
     */
    private static TextureAtlasSprite uniqueAtlasSprite(Material material, UniqueMaterialInfo info,
                                                        boolean preferPart) {
        try {
            Map<String, Map<String, TextureAtlasSprite>> sprites = CustomTextureCreator.sprites;
            if (sprites == null || sprites.isEmpty()) {
                return null;
            }
            String id = material.getIdentifier();
            if (id == null || id.isEmpty()) {
                return null;
            }
            TextureAtlasSprite best = null;
            int bestScore = Integer.MIN_VALUE;
            for (Map.Entry<String, Map<String, TextureAtlasSprite>> entry : sprites.entrySet()) {
                Map<String, TextureAtlasSprite> byMaterial = entry.getValue();
                if (byMaterial == null) {
                    continue;
                }
                TextureAtlasSprite sprite = byMaterial.get(id);
                if (!usable(sprite)) {
                    continue;
                }
                int score = uniqueSpriteScore(sprite, material, info, preferPart, entry.getKey());
                if (score > bestScore) {
                    bestScore = score;
                    best = sprite;
                }
            }
            return bestScore >= 0 ? best : null;
        } catch (Throwable t) {
            return null;
        }
    }

    private static int uniqueSpriteScore(TextureAtlasSprite sprite, Material material,
                                         UniqueMaterialInfo info, boolean preferPart) {
        return uniqueSpriteScore(sprite, material, info, preferPart,
                sprite == null ? null : sprite.getIconName());
    }

    private static int uniqueSpriteScore(TextureAtlasSprite sprite, Material material,
                                         UniqueMaterialInfo info, boolean preferPart, String baseName) {
        if (!usable(sprite)) {
            return -1;
        }
        String id = material.getIdentifier();
        String icon = lower(sprite.getIconName());
        String lowerBase = lower(baseName);
        String lowerId = lower(id);
        if (id == null || id.isEmpty() || icon == null || !icon.contains(lowerId)) {
            return -1;
        }

        int score = 1000;
        String toolPath = resourcePath(info == null ? null : info.toolResLoc);
        String toolDomain = resourceDomain(info == null ? null : info.toolResLoc);
        String partPath = resourcePath(info == null ? null : info.partResLoc);
        String partDomain = resourceDomain(info == null ? null : info.partResLoc);
        String haystack = icon + " " + (lowerBase == null ? "" : lowerBase);
        if (preferPart) {
            // The part-item icon is preferred, i.e. the runtime equivalent of
            // assets/tconstruct/textures/items/parts/<part>_<material>.png.
            if (haystack.contains("/parts/")) {
                score += 150;
            } else {
                score -= 60;
            }
            if (partPath != null && !partPath.isEmpty() && haystack.contains(partPath)) {
                score += 100;
            }
            if (partDomain != null && !partDomain.isEmpty() && haystack.contains(partDomain + ":")) {
                score += 30;
            }
        } else {
            if (toolPath != null && !toolPath.isEmpty() && haystack.contains(toolPath)) {
                score += 120;
            }
            if (toolDomain != null && !toolDomain.isEmpty() && haystack.contains(toolDomain + ":")) {
                score += 40;
            }
            if (haystack.contains("/parts/")) {
                score -= 100;
            }
        }
        // Prefer the intact sprite if both layer and broken-layer sprites exist.
        if (icon.contains("broken")) {
            score -= 60;
        }
        return score;
    }

    private static String lower(String value) {
        return value == null ? null : value.toLowerCase(java.util.Locale.ROOT);
    }

    private static String resourceDomain(String value) {
        if (value == null) {
            return null;
        }
        int colon = value.indexOf(':');
        return colon > 0 ? lower(value.substring(0, colon)) : "minecraft";
    }

    private static String resourcePath(String value) {
        if (value == null) {
            return null;
        }
        String path = value;
        int colon = path.indexOf(':');
        if (colon >= 0) {
            path = path.substring(colon + 1);
        }
        int slash = path.lastIndexOf('/');
        if (slash >= 0 && slash + 1 < path.length()) {
            path = path.substring(slash + 1);
        }
        return lower(path);
    }

    private static final class UniqueMaterialInfo {
        private ItemStack partStack;
        private String toolResLoc;
        private String partResLoc;
    }

    private static boolean isRenderedMaterialSprite(Material material, String base, TextureAtlasSprite sprite) {
        String id = material.getIdentifier();
        if (base != null) {
            try {
                if (CustomTextureCreator.exists(base + "_" + id)) {
                    return true;
                }
            } catch (Throwable ignored) {
            }
        }
        try {
            slimeknights.tconstruct.library.client.MaterialRenderInfo info = material.renderInfo;
            if (info != null && !info.useVertexColoring()) {
                return true;
            }
        } catch (Throwable ignored) {
        }
        String name = sprite.getIconName();
        return name != null && !name.equals(base) && name.contains(id);
    }

    private static boolean spriteContainsId(TextureAtlasSprite sprite, String id) {
        if (sprite == null || id == null || id.isEmpty()) {
            return false;
        }
        String name = sprite.getIconName();
        return name != null && name.toLowerCase(java.util.Locale.ROOT)
                .contains(id.toLowerCase(java.util.Locale.ROOT));
    }

    private static boolean usable(TextureAtlasSprite sprite) {
        return sprite != null && sprite.getIconWidth() > 0 && sprite.getIconHeight() > 0
                && !"missingno".equals(sprite.getIconName());
    }

    /** Reads only the item model JSON (not the texture) to find the part's base texture key. */
    private static ResourceLocation baseTexture(ItemStack stack) {
        try {
            ResourceLocation name = stack.getItem().getRegistryName();
            if (name == null) {
                return null;
            }
            String domain = name.getNamespace();
            String path = name.getPath();
            String[] candidates = {
                    "models/item/parts/" + path + ".tmat.json",
                    "models/item/parts/" + path + ".tcon.json",
                    "models/item/" + path + ".json"
            };
            IResourceManager resources = Minecraft.getMinecraft().getResourceManager();
            for (String candidate : candidates) {
                byte[] bytes = read(resources, new ResourceLocation(domain, candidate));
                if (bytes == null) {
                    continue;
                }
                com.google.gson.JsonElement element = new com.google.gson.JsonParser()
                        .parse(new String(bytes, StandardCharsets.UTF_8));
                if (element == null || !element.isJsonObject()) {
                    continue;
                }
                com.google.gson.JsonElement textures = element.getAsJsonObject().get("textures");
                if (textures == null || !textures.isJsonObject()) {
                    continue;
                }
                com.google.gson.JsonElement layer = textures.getAsJsonObject().get("layer0");
                if (layer == null) {
                    continue;
                }
                String value = layer.getAsString();
                int colon = value.indexOf(':');
                if (colon >= 0) {
                    return new ResourceLocation(value.substring(0, colon), value.substring(colon + 1));
                }
                return new ResourceLocation(value);
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static int writeSprite(File dir, TextureAtlasSprite sprite, String baseName) {
        return writeSprite(dir, sprite, baseName, 0xFFFFFF);
    }

    /** Exports the final baked sprite, applying only the color the game itself bakes into it. */
    private static int writeSprite(File dir, TextureAtlasSprite sprite, String baseName, int color) {
        try {
            if (color == 0) {
                color = 0xFFFFFF;
            }
            if (!dir.isDirectory() && !dir.mkdirs()) {
                return 0;
            }
            String base = sanitize(baseName);
            deleteStale(dir, base);

            int width = sprite.getIconWidth();
            int height = sprite.getIconHeight();
            int frames = Math.max(1, sprite.getFrameCount());
            List<BufferedImage> images = new ArrayList<BufferedImage>();
            List<Integer> delays = new ArrayList<Integer>();
            for (int frame = 0; frame < frames; frame++) {
                int[][] data = sprite.getFrameTextureData(frame);
                if (data == null || data.length == 0 || data[0] == null || data[0].length < width * height) {
                    continue;
                }
                BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
                image.setRGB(0, 0, width, height, data[0], 0, width);
                if (!hasVisiblePixels(image)) {
                    continue;
                }
                images.add(tint(image, color));
                delays.add(spriteFrameDelay(sprite, frame));
            }
            if (images.isEmpty()) {
                return 0;
            }
            if (images.size() == 1) {
                return ImageIO.write(images.get(0), "png", new File(dir, base + ".png")) ? 1 : 0;
            }
            GifWriter.write(new File(dir, base + ".gif"), images, delays);
            return 1;
        } catch (Throwable t) {
            return 0;
        }
    }

    /** Reads animation timing from the resource manager so exported GIFs match the in-game animation. */
    private static int spriteFrameDelay(TextureAtlasSprite sprite, int frame) {
        int fallback = 50;
        try {
            String icon = sprite == null ? null : sprite.getIconName();
            if (icon == null || icon.isEmpty()) {
                return fallback;
            }
            String domain = "minecraft";
            String path = icon;
            int colon = icon.indexOf(':');
            if (colon >= 0) {
                domain = icon.substring(0, colon);
                path = icon.substring(colon + 1);
            }
            byte[] meta = read(Minecraft.getMinecraft().getResourceManager(),
                    new ResourceLocation(domain, "textures/" + path + ".png.mcmeta"));
            if (meta == null) {
                return fallback;
            }
            com.google.gson.JsonElement root = new com.google.gson.JsonParser()
                    .parse(new String(meta, StandardCharsets.UTF_8));
            if (root == null || !root.isJsonObject()) {
                return fallback;
            }
            com.google.gson.JsonElement animationElement = root.getAsJsonObject().get("animation");
            if (animationElement == null || !animationElement.isJsonObject()) {
                return fallback;
            }
            com.google.gson.JsonObject animation = animationElement.getAsJsonObject();
            int frameTime = 1;
            com.google.gson.JsonElement frameTimeElement = animation.get("frametime");
            if (frameTimeElement != null && frameTimeElement.isJsonPrimitive()) {
                frameTime = Math.max(1, frameTimeElement.getAsInt());
            }
            com.google.gson.JsonElement framesElement = animation.get("frames");
            if (framesElement == null || !framesElement.isJsonArray()) {
                return frameTime * 50;
            }
            com.google.gson.JsonArray frames = framesElement.getAsJsonArray();
            if (frame < 0 || frame >= frames.size()) {
                return frameTime * 50;
            }
            com.google.gson.JsonElement entry = frames.get(frame);
            if (entry != null && entry.isJsonObject()) {
                com.google.gson.JsonElement time = entry.getAsJsonObject().get("time");
                if (time != null && time.isJsonPrimitive()) {
                    return Math.max(10, time.getAsInt() * 50);
                }
            }
            return frameTime * 50;
        } catch (Throwable ignored) {
            return fallback;
        }
    }

    private static boolean hasVisiblePixels(BufferedImage image) {
        for (int y = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++) {
                if ((image.getRGB(x, y) >>> 24) != 0) {
                    return true;
                }
            }
        }
        return false;
    }

    private static void deleteStale(File dir, String base) {
        File png = new File(dir, base + ".png");
        File gif = new File(dir, base + ".gif");
        if (png.isFile()) {
            png.delete();
        }
        if (gif.isFile()) {
            gif.delete();
        }
    }

    public static int export(File dir, ItemStack stack, String baseName) {
        return export(dir, stack, baseName, 0xFFFFFF);
    }

    public static int export(File dir, ItemStack stack, String baseName, int color) {
        if (!dir.isDirectory() && !dir.mkdirs()) {
            return 0;
        }
        if (stack == null || stack.isEmpty()) {
            return 0;
        }
        String base = sanitize(baseName);
        deleteStale(dir, base);

        String icon = iconName(stack);
        if (icon == null || icon.isEmpty() || "missingno".equals(icon)) {
            return 0;
        }
        String domain;
        String path;
        int colon = icon.indexOf(':');
        if (colon >= 0) {
            domain = icon.substring(0, colon);
            path = icon.substring(colon + 1);
        } else {
            domain = "minecraft";
            path = icon;
        }

        IResourceManager resources = Minecraft.getMinecraft().getResourceManager();
        byte[] pngBytes = read(resources, new ResourceLocation(domain, "textures/" + path + ".png"));
        if (pngBytes == null) {
            return 0;
        }
        byte[] metaBytes = read(resources, new ResourceLocation(domain, "textures/" + path + ".png.mcmeta"));

        if (metaBytes == null) {
            return writePng(new File(dir, base + ".png"), pngBytes, color);
        }
        try {
            return writeGif(new File(dir, base + ".gif"), pngBytes, metaBytes, color);
        } catch (Throwable t) {
            return writePng(new File(dir, base + ".png"), pngBytes, color);
        }
    }

    private static ItemStack uniquePartStack(Material material) {
        try {
            java.lang.reflect.Method method = material.getClass().getMethod("getUniqueToolPart");
            Object value = method.invoke(material);
            if (value instanceof ItemStack) {
                return (ItemStack) value;
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static BufferedImage tint(BufferedImage source, int color) {
        int red = (color >> 16) & 0xFF;
        int green = (color >> 8) & 0xFF;
        int blue = color & 0xFF;
        if (red == 255 && green == 255 && blue == 255) {
            return source;
        }
        BufferedImage out = new BufferedImage(source.getWidth(), source.getHeight(), BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < source.getHeight(); y++) {
            for (int x = 0; x < source.getWidth(); x++) {
                int argb = source.getRGB(x, y);
                int alpha = (argb >>> 24) & 0xFF;
                if (alpha == 0) {
                    out.setRGB(x, y, 0);
                    continue;
                }
                int r = ((argb >> 16) & 0xFF) * red / 255;
                int g = ((argb >> 8) & 0xFF) * green / 255;
                int b = (argb & 0xFF) * blue / 255;
                out.setRGB(x, y, (alpha << 24) | (r << 16) | (g << 8) | b);
            }
        }
        return out;
    }

    private static int writePng(File file, byte[] bytes) {
        return writePng(file, bytes, 0xFFFFFF);
    }

    private static int writePng(File file, byte[] bytes, int color) {
        if ((((color >> 16) & 0xFF) == 255) && (((color >> 8) & 0xFF) == 255) && ((color & 0xFF) == 255)) {
            return writeRaw(file, bytes);
        }
        try {
            BufferedImage image = ImageIO.read(new ByteArrayInputStream(bytes));
            if (image == null) {
                return writeRaw(file, bytes);
            }
            return ImageIO.write(tint(image, color), "png", file) ? 1 : 0;
        } catch (Throwable t) {
            return writeRaw(file, bytes);
        }
    }

    private static int writeGif(File file, byte[] pngBytes, byte[] metaBytes, int color) throws IOException {
        BufferedImage sheet = ImageIO.read(new ByteArrayInputStream(pngBytes));
        if (sheet == null || sheet.getWidth() <= 0) {
            return 0;
        }
        int width = sheet.getWidth();
        int height = sheet.getHeight();
        int frameCount = height / width;
        if (frameCount <= 1) {
            return writePng(new File(file.getParentFile(), stripExt(file.getName()) + ".png"), pngBytes, color);
        }

        TextureAnimation animation = TextureAnimation.parse(metaBytes, frameCount);
        if (animation == null) {
            return 0;
        }

        List<BufferedImage> frames = new ArrayList<BufferedImage>();
        List<Integer> delays = new ArrayList<Integer>();
        for (int i = 0; i < animation.indices.length; i++) {
            int index = animation.indices[i];
            BufferedImage frame = new BufferedImage(width, width, BufferedImage.TYPE_INT_ARGB);
            java.awt.Graphics2D graphics = frame.createGraphics();
            try {
                graphics.drawImage(sheet, 0, 0, width, width,
                        0, index * width, width, (index + 1) * width, null);
            } finally {
                graphics.dispose();
            }
            frames.add(tint(frame, color));
            delays.add(animation.delaysMs[i]);
        }
        if (frames.isEmpty()) {
            return 0;
        }
        GifWriter.write(file, frames, delays);
        return 1;
    }

    private static String iconName(ItemStack stack) {
        try {
            // Must use the override-resolved model. Metadata-driven models such as
            // TConEvo's tconevo:metal (metadata 20 = primal metal ingot) resolve their
            // actual layer only through ItemOverrideList.handleItemState.
            IBakedModel model = Minecraft.getMinecraft().getRenderItem()
                    .getItemModelWithOverrides(stack, null, null);
            if (model == null) {
                return null;
            }
            List<BakedQuad> quads = model.getQuads(null, null, 0L);
            TextureAtlasSprite sprite = null;
            if (quads != null) {
                for (BakedQuad quad : quads) {
                    if (quad != null) {
                        sprite = quad.getSprite();
                        if (sprite != null) {
                            break;
                        }
                    }
                }
            }
            if (sprite == null) {
                sprite = model.getParticleTexture();
            }
            return sprite == null ? null : sprite.getIconName();
        } catch (Throwable t) {
            return null;
        }
    }

    private static int writeRaw(File file, byte[] bytes) {
        OutputStream out = null;
        try {
            out = new FileOutputStream(file);
            out.write(bytes);
            return 1;
        } catch (Throwable t) {
            return 0;
        } finally {
            if (out != null) {
                try {
                    out.close();
                } catch (IOException ignored) {
                }
            }
        }
    }

    private static byte[] read(IResourceManager resources, ResourceLocation location) {
        IResource resource = null;
        try {
            resource = resources.getResource(location);
            InputStream stream = resource.getInputStream();
            ByteArrayOutputStream buffer = new ByteArrayOutputStream();
            byte[] chunk = new byte[4096];
            int read;
            while ((read = stream.read(chunk)) > 0) {
                buffer.write(chunk, 0, read);
            }
            stream.close();
            return buffer.toByteArray();
        } catch (Throwable t) {
            return null;
        } finally {
            if (resource != null) {
                try {
                    resource.close();
                } catch (Throwable ignored) {
                }
            }
        }
    }

    private static String stripExt(String name) {
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }

    private static String sanitize(String value) {
        if (value == null || value.isEmpty()) {
            return "unknown";
        }
        return value.replaceAll("[^a-zA-Z0-9._-]", "_");
    }
}
