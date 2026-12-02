import com.tgwgroup.MiRearScreenSwitcher.RearChargeCompactLayout;

import javax.imageio.ImageIO;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Path2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.io.File;

/**
 * 离线渲染 11 Ultra 副屏的紧凑排版，用于在没有真机的情况下核对字号与版式。
 * 只依赖 RearChargeCompactLayout，不依赖 Android。
 *
 * 用法：java CompactPreview <out.png> [width] [height] [scale]
 */
public final class CompactPreview {

    public static void main(String[] args) throws Exception {
        String out = args.length > 0 ? args[0] : "preview-11u.png";
        int width = args.length > 1 ? Integer.parseInt(args[1]) : 126;
        int height = args.length > 2 ? Integer.parseInt(args[2]) : 294;
        int scale = args.length > 3 ? Integer.parseInt(args[3]) : 2;

        RearChargeCompactLayout.Spec spec = demoSpec();

        java.util.List<RearChargeCompactLayout.Item> items = RearChargeCompactLayout.build(width, height, spec);
        int bad = 0;
        for (RearChargeCompactLayout.Item item : items) {
            if (item.x < -0.01f || item.y < -0.01f
                    || item.x + item.w > width + 0.01f || item.y + item.h > height + 0.01f) {
                bad++;
                System.out.printf("out of bounds: type=%d x=%.1f y=%.1f w=%.1f h=%.1f%n",
                        item.type, item.x, item.y, item.w, item.h);
            }
        }
        System.out.printf("layout %dx%d -> %d items, %d out of bounds%n", width, height, items.size(), bad);

        BufferedImage image = new BufferedImage(width * scale, height * scale, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.scale(scale, scale);
        g.setColor(new Color(10, 11, 16));
        g.fillRect(0, 0, width, height);

        for (RearChargeCompactLayout.Item item : items) {
            switch (item.type) {
                case RearChargeCompactLayout.TEXT: text(g, item); break;
                case RearChargeCompactLayout.RECT:
                    g.setColor(new Color(item.color, true));
                    if (item.radius > 0) {
                        g.fill(new RoundRectangle2D.Float(item.x, item.y, item.w, item.h, item.radius * 2, item.radius * 2));
                    } else {
                        g.fillRect(Math.round(item.x), Math.round(item.y), Math.round(item.w), Math.round(item.h));
                    }
                    break;
                case RearChargeCompactLayout.CURVE: curve(g, item); break;
                default: break;
            }
        }
        g.dispose();
        File file = new File(out);
        if (file.getParentFile() != null) file.getParentFile().mkdirs();
        ImageIO.write(image, "png", file);
        System.out.println("written " + file.getAbsolutePath());
        if (bad > 0) System.exit(1);
    }

    private static void text(Graphics2D g, RearChargeCompactLayout.Item item) {
        if (item.text == null || item.text.isEmpty()) return;
        Font base = new Font(Font.SANS_SERIF, item.bold ? Font.BOLD : Font.PLAIN, Math.round(item.size));
        g.setFont(base);
        FontMetrics fm = g.getFontMetrics();
        float ratio = Math.min(1f, Math.min(item.w / Math.max(1f, fm.stringWidth(item.text)),
                item.h / Math.max(1f, fm.getDescent() + fm.getAscent())));
        Font fitted = base.deriveFont(item.size * ratio);
        g.setFont(fitted);
        fm = g.getFontMetrics();
        float x = item.right ? item.x + item.w - fm.stringWidth(item.text) : item.x;
        float baseline = item.y + (item.h - (fm.getDescent() + fm.getAscent())) / 2f + fm.getAscent();
        g.setColor(new Color(item.color, true));
        g.drawString(item.text, x, baseline);
    }

    private static void curve(Graphics2D g, RearChargeCompactLayout.Item item) {
        if (item.points == null || item.points.isEmpty()) return;
        Path2D.Float path = new Path2D.Float();
        float lastX = item.x, lastY = item.y + item.h;
        boolean started = false;
        for (float[] point : item.points) {
            float x = item.x + point[0] * item.w;
            float y = item.y + item.h - point[1] * item.h;
            if (point[2] == 0f) path.moveTo(x, y); else path.lineTo(x, y);
            started = true; lastX = x; lastY = y;
        }
        g.setColor(new Color(item.color, true));
        g.setStroke(new BasicStroke(1.5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(path);
        if (started) {
            g.fill(new java.awt.geom.Ellipse2D.Float(lastX - 2.2f, lastY - 2.2f, 4.4f, 4.4f));
        }
    }

    private static RearChargeCompactLayout.Spec demoSpec() {
        RearChargeCompactLayout.Spec spec = new RearChargeCompactLayout.Spec();
        spec.showStatus = true;
        spec.stateText = "充电中";
        spec.showPower = true;
        spec.powerValue = "12.5";
        spec.powerUnit = " W";
        spec.showLevel = true;
        spec.levelText = "68%";
        spec.levelRatio = 0.68f;
        spec.showChart = true;
        spec.textScale = 1f;
        spec.powerColor = 0xFFBD93F9;
        spec.levelColor = 0xFF50FA7B;
        spec.detailColor = 0xFFF8F8F2;
        spec.ink = 0xFFF8F8F2;
        spec.inkSoft = 0xAAF8F8F2;
        spec.inkFaint = 0x28F8F8F2;
        spec.metrics.add(new RearChargeCompactLayout.Metric("温度", "41.2 °C", 0xFF8BE9FD));
        spec.metrics.add(new RearChargeCompactLayout.Metric("已充", "00:42", 0xFFF8F8F2));
        spec.metrics.add(new RearChargeCompactLayout.Metric("预计充满", "38 分钟", 0xFFF8F8F2));

        float[] watts = {9.8f, 10.4f, 11.1f, 10.6f, 12.0f, 12.8f, 12.4f, 12.1f, 12.6f, 12.9f,
                12.5f, 12.2f, 12.7f, 12.3f, 12.6f, 12.4f, 12.5f, 12.5f};
        float min = 8.8f, max = 13.2f;
        for (int i = 0; i < watts.length; i++) {
            float x = i / (float) (watts.length - 1);
            float y = (watts[i] - min) / (max - min);
            spec.curve.add(new float[]{x, Math.max(0f, Math.min(1f, y)), i == 0 ? 0f : 1f});
        }
        return spec;
    }
}
