package exporttic;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageTypeSpecifier;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.metadata.IIOMetadata;
import javax.imageio.metadata.IIOMetadataNode;
import javax.imageio.stream.ImageOutputStream;
import java.awt.image.BufferedImage;
import java.awt.image.IndexColorModel;
import java.awt.image.WritableRaster;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

public final class GifWriter {

    private GifWriter() {
    }

    public static void write(File file, List<BufferedImage> frames, List<Integer> delaysMs) throws IOException {
        if (frames == null || frames.isEmpty()) {
            return;
        }
        int width = frames.get(0).getWidth();
        int height = frames.get(0).getHeight();

        LinkedHashSet<Integer> colors = new LinkedHashSet<Integer>();
        boolean transparent = false;
        for (BufferedImage frame : frames) {
            for (int y = 0; y < height; y++) {
                for (int x = 0; x < width; x++) {
                    int argb = frame.getRGB(x, y);
                    if (((argb >>> 24) & 0xFF) < 128) {
                        transparent = true;
                    } else {
                        colors.add(argb & 0xFFFFFF);
                    }
                }
            }
        }

        int offset = transparent ? 1 : 0;
        if (colors.size() + offset > 256) {
            writeDirect(file, frames, delaysMs);
            return;
        }

        int bits = 1;
        while ((1 << bits) < colors.size() + offset) {
            bits++;
        }
        int paletteSize = 1 << bits;
        byte[] r = new byte[paletteSize];
        byte[] g = new byte[paletteSize];
        byte[] b = new byte[paletteSize];
        Map<Integer, Integer> index = new HashMap<Integer, Integer>();
        int cursor = offset;
        for (Integer rgb : colors) {
            index.put(rgb, cursor);
            r[cursor] = (byte) ((rgb >> 16) & 0xFF);
            g[cursor] = (byte) ((rgb >> 8) & 0xFF);
            b[cursor] = (byte) (rgb & 0xFF);
            cursor++;
        }
        IndexColorModel colorModel = transparent
                ? new IndexColorModel(bits, paletteSize, r, g, b, 0)
                : new IndexColorModel(bits, paletteSize, r, g, b);

        List<BufferedImage> indexed = new ArrayList<BufferedImage>();
        for (BufferedImage frame : frames) {
            BufferedImage out = new BufferedImage(width, height, BufferedImage.TYPE_BYTE_INDEXED, colorModel);
            WritableRaster raster = out.getRaster();
            for (int y = 0; y < height; y++) {
                for (int x = 0; x < width; x++) {
                    int argb = frame.getRGB(x, y);
                    int sample;
                    if (((argb >>> 24) & 0xFF) < 128) {
                        sample = 0;
                    } else {
                        Integer found = index.get(argb & 0xFFFFFF);
                        sample = found == null ? 0 : found;
                    }
                    raster.setSample(x, y, 0, sample);
                }
            }
            indexed.add(out);
        }

        ImageWriter writer = ImageIO.getImageWritersByFormatName("gif").next();
        ImageOutputStream output = ImageIO.createImageOutputStream(file);
        try {
            writer.setOutput(output);
            writer.prepareWriteSequence(null);
            for (int i = 0; i < indexed.size(); i++) {
                ImageWriteParam param = writer.getDefaultWriteParam();
                IIOMetadata metadata = writer.getDefaultImageMetadata(
                        new ImageTypeSpecifier(indexed.get(i)), param);
                configure(metadata, delaysMs.get(i), transparent, i == 0);
                writer.writeToSequence(new IIOImage(indexed.get(i), null, metadata), param);
            }
            writer.endWriteSequence();
        } finally {
            output.close();
            writer.dispose();
        }
    }

    private static void writeDirect(File file, List<BufferedImage> frames, List<Integer> delaysMs) throws IOException {
        ImageWriter writer = ImageIO.getImageWritersByFormatName("gif").next();
        ImageOutputStream output = ImageIO.createImageOutputStream(file);
        try {
            writer.setOutput(output);
            writer.prepareWriteSequence(null);
            for (int i = 0; i < frames.size(); i++) {
                ImageWriteParam param = writer.getDefaultWriteParam();
                IIOMetadata metadata = writer.getDefaultImageMetadata(
                        new ImageTypeSpecifier(frames.get(i)), param);
                configure(metadata, delaysMs.get(i), false, i == 0);
                writer.writeToSequence(new IIOImage(frames.get(i), null, metadata), param);
            }
            writer.endWriteSequence();
        } finally {
            output.close();
            writer.dispose();
        }
    }

    private static void configure(IIOMetadata metadata, int delayMs, boolean transparent, boolean first) {
        try {
            String format = metadata.getNativeMetadataFormatName();
            IIOMetadataNode root = (IIOMetadataNode) metadata.getAsTree(format);

            IIOMetadataNode lsd = child(root, "LogicalScreenDescriptor");
            lsd.setAttribute("backgroundColorIndex", "0");

            IIOMetadataNode gce = child(root, "GraphicControlExtension");
            // Transparent frames must clear back to the background; leaving disposal at
            // "none" makes earlier frames bleed through and corrupts the animation.
            gce.setAttribute("disposalMethod",
                    transparent ? "restoreToBackgroundColor" : "doNotDispose");
            gce.setAttribute("userInputFlag", "FALSE");
            gce.setAttribute("transparentColorFlag", transparent ? "TRUE" : "FALSE");
            gce.setAttribute("delayTime", String.valueOf(Math.max(1, delayMs / 10)));
            gce.setAttribute("transparentColorIndex", "0");

            if (first) {
                IIOMetadataNode extensions = child(root, "ApplicationExtensions");
                IIOMetadataNode loop = new IIOMetadataNode("ApplicationExtension");
                loop.setAttribute("applicationID", "NETSCAPE");
                loop.setAttribute("authenticationCode", "2.0");
                loop.setUserObject(new byte[]{0x1, 0x0, 0x0});
                extensions.appendChild(loop);
            }

            metadata.setFromTree(format, root);
        } catch (Throwable ignored) {
        }
    }

    private static IIOMetadataNode child(IIOMetadataNode root, String name) {
        for (int i = 0; i < root.getLength(); i++) {
            if (root.item(i).getNodeName().equalsIgnoreCase(name)) {
                return (IIOMetadataNode) root.item(i);
            }
        }
        IIOMetadataNode node = new IIOMetadataNode(name);
        root.appendChild(node);
        return node;
    }
}
