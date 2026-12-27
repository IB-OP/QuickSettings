package com.ibop.quickpanel;

import android.animation.ValueAnimator;
import android.content.Context;
import android.content.Intent;
import android.graphics.*;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.animation.PathInterpolator;
import android.widget.OverScroller;
import java.util.ArrayList;
import java.util.List;

/** The recent apps screen: a row of cards. Swipe sideways to browse, up to close, tap to open. */
final class RecentsView extends View {
    private static final class Card {
        final Recents.App app;
        /** how far it has been lifted, and where it sits while neighbours close the gap */
        float lift, slot;
        boolean leaving;
        Card(Recents.App app, int slot) { this.app = app; this.slot = slot; }
    }

    private final Runnable done;
    private final List<Card> cards = new ArrayList<>();
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final TextPaint words = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final RectF box = new RectF(), button = new RectF();
    private final Path round = new Path();
    private final OverScroller scroller;
    private final float d;
    private final boolean offerPreviews;
    private final RectF hint = new RectF();
    private final Bitmap wallpaper;
    private float scroll, shown, grow;
    private Card dragged, opening;
    private boolean sideways, vertical, closing;
    private float downX, downY, startScroll;
    private VelocityTracker speed;
    private long last;

    RecentsView(Context context, Runnable done) {
        super(context);
        this.done = done;
        d = getResources().getDisplayMetrics().density;
        scroller = new OverScroller(context);
        wallpaper = Wallpaper.get(context);
        offerPreviews = android.os.Build.VERSION.SDK_INT < 30 && Capture.projection == null
            && context.getSharedPreferences("panel", Context.MODE_PRIVATE).getBoolean("previews", true);
        List<Recents.App> apps = Recents.load(context);
        for (int i = 0; i < apps.size(); i++) cards.add(new Card(apps.get(i), i));
        setContentDescription("Recent apps");
    }

    private float cardWidth() { return getHeight() > getWidth() ? getWidth() * 0.68f : getWidth() * 0.36f; }
    private float cardHeight() { return getHeight() > getWidth() ? getHeight() * 0.62f : getHeight() * 0.64f; }
    private float step() { return cardWidth() + 16 * d; }
    private float maxScroll() { return Math.max(0, (cards.size() - 1) * step()); }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        animateShown(1, null);
    }

    private void animateShown(float to, Runnable then) {
        ValueAnimator a = ValueAnimator.ofFloat(shown, to);
        a.setDuration(to > 0 ? 420 : 220);
        a.setInterpolator(new PathInterpolator(0.2f, 0f, 0f, 1f));
        a.addUpdateListener(v -> { shown = (float) v.getAnimatedValue(); invalidate(); });
        if (then != null) {
            a.addListener(new android.animation.AnimatorListenerAdapter() {
                @Override public void onAnimationEnd(android.animation.Animator animation) { post(then); }
            });
        }
        a.start();
    }

    private void leave() {
        if (closing) return;
        closing = true;
        animateShown(0, done);
    }

    /** Where card `i` is drawn. */
    private void place(Card card) {
        float cx = getWidth() / 2f + card.slot * step() - scroll;
        float cy = getHeight() * 0.47f - card.lift;
        // the middle one is largest; the others come in from the right as the screen appears
        float distance = Math.min(1, Math.abs(cx - getWidth() / 2f) / step());
        float size = (1 - 0.08f * distance) * (0.86f + 0.14f * shown);
        cx += (1 - shown) * (220 + 90 * Math.max(0, card.slot)) * d;
        float w = cardWidth() * size, h = cardHeight() * size;
        box.set(cx - w / 2, cy - h / 2, cx + w / 2, cy + h / 2);
        if (card == opening) {
            box.set(box.left * (1 - grow), box.top * (1 - grow), box.right + (getWidth() - box.right) * grow, box.bottom + (getHeight() - box.bottom) * grow);
        }
    }

    @Override protected void onDraw(Canvas canvas) {
        long now = System.nanoTime();
        float dt = last == 0 || now - last > 100_000_000L ? 1 / 60f : (now - last) / 1e9f;
        last = now;
        boolean moving = false;
        if (scroller.computeScrollOffset()) { scroll = scroller.getCurrX(); moving = true; }
        float k = 1 - (float) Math.exp(-14 * dt);
        for (int i = cards.size() - 1; i >= 0; i--) {
            Card c = cards.get(i);
            if (c.leaving) {
                c.lift += getHeight() * 3.2f * dt;
                moving = true;
                if (c.lift > getHeight()) {
                    Recents.close(getContext(), c.app.pkg);
                    cards.remove(i);
                    if (cards.isEmpty()) post(this::leave);
                }
            } else if (c != dragged && c.lift != 0) {
                c.lift += -c.lift * k;
                if (Math.abs(c.lift) < 1) c.lift = 0;
                moving = true;
            }
        }
        for (int i = 0; i < cards.size(); i++) {
            Card c = cards.get(i);
            if (Math.abs(c.slot - i) > 0.002f) { c.slot += (i - c.slot) * k; moving = true; } else c.slot = i;
        }
        if (scroll > maxScroll() && dragged == null && !sideways && scroller.isFinished()) {
            scroll += (maxScroll() - scroll) * k;
            if (scroll - maxScroll() < 1) scroll = maxScroll();
            moving = true;
        }

        // its own background, never whatever app happens to be open
        paint.setShader(null);
        paint.setAlpha(Math.round(255 * Math.min(1, shown * 2)));
        if (wallpaper != null) {
            canvas.drawBitmap(wallpaper, null, new RectF(0, 0, getWidth(), getHeight()), paint);
        } else {
            paint.setShader(new LinearGradient(0, 0, 0, getHeight(), 0xff2b2238, 0xff121016, Shader.TileMode.CLAMP));
            canvas.drawRect(0, 0, getWidth(), getHeight(), paint);
            paint.setShader(null);
        }
        canvas.drawColor(Color.argb(Math.round(110 * shown), 14, 12, 18));
        words.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        words.setTextAlign(Paint.Align.CENTER);
        if (cards.isEmpty()) {
            words.setColor(Color.argb(Math.round(255 * shown), 243, 238, 250));
            words.setTextSize(16 * d);
            canvas.drawText("Apps you open will appear here", getWidth() / 2f, getHeight() / 2f, words);
        }
        for (Card c : cards) {
            if (c != opening) card(canvas, c);
        }
        if (opening != null) card(canvas, opening);

        boolean portrait = getHeight() > getWidth();
        String label = cards.isEmpty() ? "Close" : "Close all";
        float cx = getWidth() / 2f, cy = getHeight() * (portrait ? 0.87f : 0.91f) + (1 - shown) * 80 * d;
        button.set(cx - 64 * d, cy - 22 * d, cx + 64 * d, cy + 22 * d);
        paint.setShader(null);
        paint.setColor(Color.argb(Math.round(235 * shown), 243, 238, 250));
        canvas.drawRoundRect(button, 22 * d, 22 * d, paint);
        words.setColor(Color.argb(Math.round(255 * shown), 31, 26, 38));
        words.setTextSize(14 * d);
        canvas.drawText(label, cx, cy + 5 * d, words);
        if (offerPreviews) {
            hint.set(cx - 100 * d, 36 * d, cx + 100 * d, 70 * d);
            paint.setColor(Color.argb(Math.round(70 * shown), 255, 255, 255));
            canvas.drawRoundRect(hint, 17 * d, 17 * d, paint);
            words.setColor(Color.argb(Math.round(255 * shown), 243, 238, 250));
            words.setTextSize(13 * d);
            canvas.drawText("Tap to turn on previews", cx, hint.centerY() + 5 * d, words);
        }
        if (moving) postInvalidateOnAnimation();
    }

    private void card(Canvas canvas, Card c) {
        place(c);
        if (box.right < 0 || box.left > getWidth()) return;
        int alpha = Math.round(255 * shown * Math.max(0, 1 - Math.max(0, c.lift) / (getHeight() * 0.7f)));
        float corner = 24 * d * (c == opening ? 1 - grow : 1);
        round.rewind();
        round.addRoundRect(box, corner, corner, Path.Direction.CW);
        paint.setColor(Color.argb(alpha, 37, 32, 46));
        canvas.drawPath(round, paint);
        Bitmap shot = c.app.preview;
        if (shot != null) {
            canvas.save();
            canvas.clipPath(round);
            float scale = Math.max(box.width() / shot.getWidth(), box.height() / shot.getHeight());
            float w = shot.getWidth() * scale, h = shot.getHeight() * scale;
            paint.setAlpha(alpha);
            canvas.drawBitmap(shot, null, new RectF(box.centerX() - w / 2, box.top, box.centerX() + w / 2, box.top + h), paint);
            canvas.restore();
        } else {
            int size = Math.round(Math.min(box.width(), box.height()) * 0.34f);
            c.app.icon.setBounds(Math.round(box.centerX()) - size / 2, Math.round(box.centerY()) - size / 2,
                Math.round(box.centerX()) + size / 2, Math.round(box.centerY()) + size / 2);
            c.app.icon.setAlpha(alpha);
            c.app.icon.draw(canvas);
        }
        if (c == opening && grow > 0.3f) return;
        // icon and name above the card
        int icon = Math.round(30 * d), top = Math.round(box.top - 40 * d);
        words.setTextSize(13 * d);
        CharSequence name = TextUtils.ellipsize(c.app.name, words, box.width() - 50 * d, TextUtils.TruncateAt.END);
        float text = words.measureText(name, 0, name.length());
        float x = box.centerX() - (icon + 8 * d + text) / 2;
        c.app.icon.setBounds(Math.round(x), top, Math.round(x) + icon, top + icon);
        c.app.icon.setAlpha(alpha);
        c.app.icon.draw(canvas);
        words.setTextAlign(Paint.Align.LEFT);
        words.setColor(Color.argb(alpha, 243, 238, 250));
        canvas.drawText(name, 0, name.length(), x + icon + 8 * d, top + icon / 2f + 5 * d, words);
        words.setTextAlign(Paint.Align.CENTER);
    }

    private Card at(float x, float y) {
        for (Card c : cards) {
            place(c);
            if (box.contains(x, y)) return c;
        }
        return null;
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (closing || opening != null) return true;
        float x = e.getX(), y = e.getY();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                scroller.forceFinished(true);
                downX = x;
                downY = y;
                startScroll = scroll;
                sideways = vertical = false;
                dragged = null;
                speed = VelocityTracker.obtain();
                speed.addMovement(e);
                break;
            case MotionEvent.ACTION_MOVE: {
                if (speed == null) break;
                speed.addMovement(e);
                float dx = x - downX, dy = y - downY;
                if (!sideways && !vertical && Math.max(Math.abs(dx), Math.abs(dy)) > 9 * d) {
                    if (Math.abs(dx) > Math.abs(dy)) sideways = true;
                    else { vertical = true; dragged = at(downX, downY); }
                }
                if (sideways) {
                    float wanted = startScroll - dx;
                    // resist past either end
                    scroll = wanted < 0 ? wanted * 0.35f : wanted > maxScroll() ? maxScroll() + (wanted - maxScroll()) * 0.35f : wanted;
                } else if (dragged != null) {
                    dragged.lift = dy < 0 ? -dy : -dy * 0.2f;
                }
                break;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL: {
                if (speed == null) break;
                speed.computeCurrentVelocity(1000);
                float vx = speed.getXVelocity(), vy = speed.getYVelocity();
                speed.recycle();
                speed = null;
                boolean tap = e.getActionMasked() == MotionEvent.ACTION_UP && !sideways && !vertical;
                if (sideways) {
                    // glide on, then settle with a card in the middle
                    float aim = scroll - vx * 0.18f;
                    float target = Math.max(0, Math.min(maxScroll(), Math.round(aim / step()) * step()));
                    scroller.startScroll(Math.round(scroll), 0, Math.round(target - scroll), 0, 340);
                    sideways = false;
                } else if (dragged != null) {
                    if (dragged.lift > cardHeight() * 0.25f || (vy < -900 * d && dragged.lift > 20 * d)) {
                        dragged.leaving = true;
                        performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                    }
                } else if (vertical && y - downY > 80 * d) {
                    leave();
                } else if (tap) {
                    performClick();
                    tapped(x, y);
                }
                dragged = null;
                break;
            }
        }
        invalidate();
        return true;
    }

    private void tapped(float x, float y) {
        if (offerPreviews && hint.contains(x, y)) {
            getContext().startActivity(new Intent(getContext(), CaptureActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            done.run();
            return;
        }
        if (button.contains(x, y)) {
            if (cards.isEmpty()) {
                leave();
            } else {
                // one after another
                for (int i = 0; i < cards.size(); i++) {
                    Card c = cards.get(i);
                    postDelayed(() -> { c.leaving = true; invalidate(); }, 60L * Math.min(i, 6));
                }
            }
            return;
        }
        Card c = at(x, y);
        if (c == null) { leave(); return; }
        opening = c;
        ValueAnimator a = ValueAnimator.ofFloat(0, 1);
        a.setDuration(300);
        a.setInterpolator(new PathInterpolator(0.2f, 0f, 0f, 1f));
        a.addUpdateListener(v -> { grow = (float) v.getAnimatedValue(); invalidate(); });
        a.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(android.animation.Animator animation) {
                Recents.open(getContext(), c.app.pkg);
                postDelayed(done, 180);
            }
        });
        a.start();
    }

    @Override public boolean performClick() { super.performClick(); return true; }
}
