import exporttic.GifWriter;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.ArrayList;
import java.util.List;

public final class GifWriterTest {
    public static void main(String[] args) throws Exception {
        BufferedImage sheet = ImageIO.read(new File(args[0]));
        int width = 16;
        int frames = sheet.getHeight() / width;
        List<BufferedImage> images = new ArrayList<BufferedImage>();
        List<Integer> delays = new ArrayList<Integer>();
        for (int i = 0; i < frames; i++) {
            images.add(sheet.getSubimage(0, i * width, width, width));
            delays.add(100);
        }
        GifWriter.write(new File(args[1]), images, delays);
        System.out.println("frames=" + frames);
    }
}
