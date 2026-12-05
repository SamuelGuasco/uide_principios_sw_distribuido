package ec.edu.uide.moviechallenge.tcp.ui;

import java.awt.*;
import java.awt.image.BufferedImage;
import javax.swing.JPanel;

/** Escalado al dibujar, sin recortar ni deformar la imagen recibida. */
public final class ImagePanel extends JPanel {
    private BufferedImage image;
    public ImagePanel() { setOpaque(false); setPreferredSize(new Dimension(360, 360)); setMinimumSize(new Dimension(180, 180)); }
    public void setImage(BufferedImage image) { this.image = image; repaint(); }
    @Override protected void paintComponent(Graphics graphics) {
        super.paintComponent(graphics);
        Graphics2D g = (Graphics2D) graphics.create();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setColor(CinemaTheme.PANEL); g.fillRoundRect(0, 0, getWidth(), getHeight(), 20, 20);
            if (image == null) { return; }
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            double scale = Math.min((getWidth() - 20.0) / image.getWidth(), (getHeight() - 20.0) / image.getHeight());
            if (scale <= 0) { return; }
            int width = (int) (image.getWidth() * scale), height = (int) (image.getHeight() * scale);
            g.drawImage(image, (getWidth() - width) / 2, (getHeight() - height) / 2, width, height, null);
        } finally { g.dispose(); }
    }
}
