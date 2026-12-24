package local.portal.home;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.drawable.Drawable;

/** A coloured circle with someone's initials. Meta doesn't share the contacts' pictures. */
final class Face extends Drawable {
    private static final int[] COLOURS = {0xFF1A73E8, 0xFFD9480F, 0xFF2B8A3E, 0xFF9C36B5, 0xFF0B7285, 0xFFC2255C};

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final String initials;
    private final int colour;

    Face(String name) {
        StringBuilder b = new StringBuilder();
        for (String part : name.trim().split("\\s+")) if (b.length() < 2) b.append(part.substring(0, 1));
        initials = b.toString().toUpperCase(java.util.Locale.ROOT);
        colour = COLOURS[Math.floorMod(name.hashCode(), COLOURS.length)];
        paint.setTextAlign(Paint.Align.CENTER);
    }

    @Override public void draw(Canvas c) {
        c.drawColor(colour); // The button cuts it round.
        paint.setColor(0xFFFFFFFF);
        paint.setTextSize(getBounds().height() * 0.4f);
        c.drawText(initials, getBounds().exactCenterX(),
                getBounds().exactCenterY() - (paint.ascent() + paint.descent()) / 2, paint);
    }

    @Override public void setAlpha(int alpha) {}

    @Override public void setColorFilter(ColorFilter filter) {}

    @Override public int getOpacity() {
        return PixelFormat.OPAQUE;
    }
}
