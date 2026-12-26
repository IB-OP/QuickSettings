package com.ibop.quickpanel;

import android.graphics.*;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.text.TextUtils;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.WeakHashMap;

/** Paints the engine's drawing commands with the GPU. */
final class Painter {
    /** Where the words and pictures named by the commands come from. */
    interface Source {
        String text(int source);
        Bitmap image(int source);
    }

    private static Path[] icons;
    private static final Typeface REGULAR = Typeface.create("sans-serif", Typeface.NORMAL);
    private static final Typeface MEDIUM = Typeface.create("sans-serif-medium", Typeface.NORMAL);

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint picture = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final TextPaint words = new TextPaint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG | Paint.LINEAR_TEXT_FLAG);
    private final RectF box = new RectF();
    private final Path shape = new Path();
    private final float[] corners = new float[8];
    private final Matrix matrix = new Matrix();
    private final Map<Bitmap, BitmapShader> shaders = new WeakHashMap<>();
    private final Map<String, CharSequence[]> broken = new LinkedHashMap<String, CharSequence[]>(64, 0.75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, CharSequence[]> e) { return size() > 200; }
    };

    Painter() {
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeWidth(2);
        stroke.setStrokeCap(Paint.Cap.ROUND);
        stroke.setStrokeJoin(Paint.Join.ROUND);
        if (icons == null) icons = loadIcons(Native.icons());
    }

    private static Path[] loadIcons(int[] d) {
        Path[] out = new Path[d[0]];
        int at = 1;
        for (int n = 0; n < out.length; n++) {
            int end = at + 1 + d[at];
            Path p = new Path();
            int i = at + 1;
            while (i < end) {
                int verb = d[i++];
                if (verb == 0) { p.moveTo(f(d, i), f(d, i + 1)); i += 2; }
                else if (verb == 1) { p.lineTo(f(d, i), f(d, i + 1)); i += 2; }
                else if (verb == 2) { p.quadTo(f(d, i), f(d, i + 1), f(d, i + 2), f(d, i + 3)); i += 4; }
                else if (verb == 3) { p.cubicTo(f(d, i), f(d, i + 1), f(d, i + 2), f(d, i + 3), f(d, i + 4), f(d, i + 5)); i += 6; }
                else p.close();
            }
            out[n] = p;
            at = end;
        }
        return out;
    }

    private static float f(int[] d, int i) { return Float.intBitsToFloat(d[i]); }

    private static void textStyle(TextPaint p, float size, boolean bold) {
        p.setTextSize(size);
        p.setTypeface(bold ? MEDIUM : REGULAR);
    }

    /** One of the engine's icons, for views that draw themselves. */
    void icon(Canvas canvas, int id, float x, float y, float size, int colour) {
        stroke.setColor(colour);
        canvas.save();
        canvas.translate(x, y);
        canvas.scale(size / 24f, size / 24f);
        canvas.drawPath(icons[id], stroke);
        canvas.restore();
    }

    /** How many lines `text` takes at the card's full width. */
    static int countLines(String text) {
        TextPaint p = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        textStyle(p, 13, false);
        return StaticLayout.Builder.obtain(text, 0, text.length(), p, 270).build().getLineCount();
    }

    private void setBox(int[] c, int i) {
        float x = f(c, i), y = f(c, i + 1);
        box.set(x, y, x + f(c, i + 2), y + f(c, i + 3));
    }

    /** `commands` starts at index 1; index 0 is the "still moving" flag. Units are the engine's dp. */
    void draw(Canvas canvas, int[] c, Source source) {
        int i = 1;
        while (i < c.length) {
            switch (c[i]) {
                case 0: { // rectangle with a radius per corner
                    setBox(c, i + 1);
                    for (int k = 0; k < 4; k++) corners[k * 2] = corners[k * 2 + 1] = f(c, i + 5 + k);
                    fill.setColor(c[i + 9]);
                    if (corners[0] == corners[2] && corners[0] == corners[4] && corners[0] == corners[6]) {
                        canvas.drawRoundRect(box, corners[0], corners[0], fill);
                    } else {
                        shape.rewind();
                        shape.addRoundRect(box, corners, Path.Direction.CW);
                        canvas.drawPath(shape, fill);
                    }
                    i += 10;
                    break;
                }
                case 1: { // gradient
                    setBox(c, i + 1);
                    fill.setColor(0xff000000);
                    fill.setShader(new LinearGradient(box.left, box.top, box.right, box.bottom, c[i + 6], c[i + 7], Shader.TileMode.CLAMP));
                    canvas.drawRoundRect(box, f(c, i + 5), f(c, i + 5), fill);
                    fill.setShader(null);
                    i += 8;
                    break;
                }
                case 2: { // icon
                    float size = f(c, i + 4) / 24f;
                    Paint p = c[i + 6] != 0 ? fill : stroke;
                    p.setColor(c[i + 5]);
                    canvas.save();
                    canvas.translate(f(c, i + 2), f(c, i + 3));
                    canvas.scale(size, size);
                    canvas.drawPath(icons[c[i + 1]], p);
                    canvas.restore();
                    i += 7;
                    break;
                }
                case 3: {
                    String text = source.text(c[i + 1]);
                    if (text != null && !text.isEmpty()) {
                        textStyle(words, f(c, i + 4), c[i + 6] != 0);
                        words.setColor(c[i + 5]);
                        text(canvas, text, f(c, i + 2), f(c, i + 3), f(c, i + 7), c[i + 8], c[i + 9]);
                    }
                    i += 10;
                    break;
                }
                case 4: { // picture, cropped to fill
                    setBox(c, i + 2);
                    Bitmap b = source.image(c[i + 1]);
                    if (b != null && box.width() > 0 && box.height() > 0) {
                        BitmapShader shader = shaders.get(b);
                        if (shader == null) {
                            shader = new BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
                            shaders.put(b, shader);
                        }
                        float scale = Math.max(box.width() / b.getWidth(), box.height() / b.getHeight());
                        matrix.setScale(scale, scale);
                        matrix.postTranslate(box.centerX() - b.getWidth() * scale / 2, box.centerY() - b.getHeight() * scale / 2);
                        shader.setLocalMatrix(matrix);
                        picture.setShader(shader);
                        picture.setAlpha(Math.round(f(c, i + 7) * 255));
                        canvas.drawRoundRect(box, f(c, i + 6), f(c, i + 6), picture);
                        picture.setShader(null);
                    }
                    i += 8;
                    break;
                }
                case 5: { // clip
                    setBox(c, i + 1);
                    float radius = f(c, i + 5);
                    canvas.save();
                    if (radius > 0) {
                        shape.rewind();
                        shape.addRoundRect(box, radius, radius, Path.Direction.CW);
                        canvas.clipPath(shape);
                    } else {
                        canvas.clipRect(box);
                    }
                    i += 6;
                    break;
                }
                case 6:
                    canvas.restore();
                    i += 1;
                    break;
                default:
                    return;
            }
        }
    }

    private void text(Canvas canvas, String text, float x, float y, float room, int align, int max) {
        String key = max + "/" + room + "/" + words.getTextSize() + "/" + words.getTypeface().hashCode() + "/" + text;
        CharSequence[] lines = broken.get(key);
        if (lines == null) {
            lines = wrap(text, room, max);
            broken.put(key, lines);
        }
        for (int n = 0; n < lines.length; n++) {
            CharSequence line = lines[n];
            float left = x;
            if (align != 0) {
                float width = words.measureText(line, 0, line.length());
                left -= align == 1 ? width / 2 : width;
            }
            canvas.drawText(line, 0, line.length(), left, y + n * 18, words);
        }
    }

    /** At most `max` lines; the last one ends in an ellipsis if there is more. */
    private CharSequence[] wrap(String text, float room, int max) {
        if (max <= 1) {
            return new CharSequence[]{TextUtils.ellipsize(text.replace('\n', ' '), words, room, TextUtils.TruncateAt.END)};
        }
        StaticLayout layout = StaticLayout.Builder.obtain(text, 0, text.length(), words, (int) room)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL).build();
        int count = Math.min(max, layout.getLineCount());
        CharSequence[] out = new CharSequence[count];
        for (int n = 0; n < count; n++) {
            int start = layout.getLineStart(n);
            if (n == count - 1 && layout.getLineCount() > count) {
                out[n] = TextUtils.ellipsize(text.substring(start).replace('\n', ' '), words, room, TextUtils.TruncateAt.END);
            } else {
                out[n] = text.substring(start, layout.getLineEnd(n)).trim();
            }
        }
        return out;
    }
}
