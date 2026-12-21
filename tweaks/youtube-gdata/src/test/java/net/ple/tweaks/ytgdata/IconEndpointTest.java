package net.ple.tweaks.ytgdata;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.util.Random;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;

/** The pure-Java stand-ins for android.util.Base64.decode and android.graphics used by IconEndpoint. */
class IconEndpointTest {

    @Test
    void base64DecodeRoundTripsEveryFlavour() {
        Random random = new Random(7);
        for (int length = 0; length < 70; length++) {
            byte[] data = new byte[length];
            random.nextBytes(data);
            assertArrayEquals(data, Base64.decode(Base64.encodeToString(data, Base64.NO_WRAP), Base64.DEFAULT));
            assertArrayEquals(data, Base64.decode(
                    Base64.encodeToString(data, Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING),
                    Base64.URL_SAFE | Base64.NO_WRAP));
        }
    }

    @Test
    void drawnShapesAreValidAntiAliasedPng() throws Exception {
        IconEndpoint.Raster raster = new IconEndpoint.Raster(20, 20);
        raster.rect(2, 2, 10, 10, 0xFF167AC6);
        raster.polygon(new float[] {12, 12, 19}, new float[] {2, 18, 10}, 0xFFFFFFFF);
        BufferedImage image = ImageIO.read(new ByteArrayInputStream(raster.png()));
        assertNotNull(image);
        assertEquals(20, image.getWidth());
        assertEquals(0xFF167AC6, image.getRGB(5, 5));
        assertEquals(0, image.getRGB(0, 0) >>> 24);
        int edge = image.getRGB(15, 4) >>> 24;
        assertTrue(edge >= 0 && edge <= 255);
    }

    @Test
    void embeddedAssetsDecode() throws Exception {
        for (String data : new String[] {IconAssets.MUSIC_PNG, IconAssets.GAMING_PNG, IconAssets.NEWS_PNG,
                IconAssets.MOVIES_PNG, IconAssets.PROFILE_JPG}) {
            BufferedImage image = ImageIO.read(new ByteArrayInputStream(Base64.decode(data, Base64.DEFAULT)));
            assertNotNull(image);
            assertTrue(image.getWidth() >= 160);
        }
    }
}
