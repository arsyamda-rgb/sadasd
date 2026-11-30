package net.veyrion.identity;
import net.veyrion.identity.hud.PortraitRenderer;
import org.junit.jupiter.api.Test;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import static org.junit.jupiter.api.Assertions.*;
class PortraitTest {
    @Test void rendersHeadToWaistFigure() throws Exception {
        System.setProperty("java.awt.headless", "true");
        BufferedImage skin = ImageIO.read(PortraitTest.class.getResourceAsStream("/assets/default_skin.png"));
        int[][] px = PortraitRenderer.render(skin, false);
        assertEquals(PortraitRenderer.ROWS, px.length); assertEquals(PortraitRenderer.COLS, px[0].length);
        int filled = 0; for (int[] r : px) for (int v : r) if (v != 0) filled++;
        assertTrue(filled > 300, "figure should cover a meaningful area"); assertEquals(0, px[0][0], "corner must stay transparent");
        assertDoesNotThrow(() -> PortraitRenderer.render(new BufferedImage(64, 32, BufferedImage.TYPE_INT_ARGB), true)); // legacy 64x32 + slim
    }
}
