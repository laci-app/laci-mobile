package id.laci.hp;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.os.Build;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;
import java.util.ArrayList;
import java.util.List;

/** The photo with four points to drag to the corners of the paper. */
public class Corners extends View {
    /** x and y of top left, top right, bottom right, bottom left, as parts of the photo. */
    float[] at = start();

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final RectF box = new RectF();
    private final Path line = new Path();
    private Bitmap photo;
    private int held = -1;
    private float gapX, gapY;

    public Corners(Context c, AttributeSet set) {
        super(c, set);
    }

    private static float[] start() {
        return new float[] {.08f, .08f, .92f, .08f, .92f, .92f, .08f, .92f};
    }

    void show(Bitmap photo, boolean fresh) {
        this.photo = photo;
        if (fresh || at == null || at.length != 8) at = start();
        place();
    }

    @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        place();
    }

    /** Leaves room around the photo, else a point at the edge would be the back gesture. */
    private void place() {
        if (photo == null || getWidth() == 0) return;
        float room = Ui.dp(this, 28);
        float scale = Math.min((getWidth() - 2 * room) / photo.getWidth(), (getHeight() - 2 * room) / photo.getHeight());
        float w = Math.max(1, photo.getWidth() * scale), h = Math.max(1, photo.getHeight() * scale);
        box.set(0, 0, w, h);
        box.offset((getWidth() - w) / 2, (getHeight() - h) / 2);
        free();
        invalidate();
    }

    private void free() {
        if (Build.VERSION.SDK_INT < 29) return;
        List<Rect> rects = new ArrayList<>();
        int r = Ui.dp(this, 24);
        for (int i = 0; i < 4; i++) rects.add(new Rect((int) x(i) - r, (int) y(i) - r, (int) x(i) + r, (int) y(i) + r));
        setSystemGestureExclusionRects(rects);
    }

    private float x(int i) { return box.left + at[2 * i] * box.width(); }

    private float y(int i) { return box.top + at[2 * i + 1] * box.height(); }

    @Override protected void onDraw(Canvas canvas) {
        if (photo == null) return;
        canvas.drawBitmap(photo, null, box, paint);
        line.rewind();
        for (int i = 0; i < 4; i++) if (i == 0) line.moveTo(x(i), y(i)); else line.lineTo(x(i), y(i));
        line.close();
        paint.setStrokeWidth(Ui.dp(this, 2));
        paint.setColor(getContext().getColor(R.color.accent));
        paint.setStyle(Paint.Style.STROKE);
        canvas.drawPath(line, paint);
        for (int i = 0; i < 4; i++) {
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(getContext().getColor(R.color.card));
            canvas.drawCircle(x(i), y(i), Ui.dp(this, 11), paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setColor(getContext().getColor(R.color.accent));
            canvas.drawCircle(x(i), y(i), Ui.dp(this, 11), paint);
        }
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (photo == null) return false;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                held = 0;
                for (int i = 1; i < 4; i++) {
                    if (Math.hypot(x(i) - e.getX(), y(i) - e.getY()) < Math.hypot(x(held) - e.getX(), y(held) - e.getY())) held = i;
                }
                // The point keeps its distance to the finger, so the corner stays visible next to it.
                gapX = x(held) - e.getX();
                gapY = y(held) - e.getY();
                return true;
            case MotionEvent.ACTION_MOVE:
                if (held < 0) return true;
                at[2 * held] = Math.max(0, Math.min(1, (e.getX() + gapX - box.left) / box.width()));
                at[2 * held + 1] = Math.max(0, Math.min(1, (e.getY() + gapY - box.top) / box.height()));
                invalidate();
                return true;
            default:
                held = -1;
                free();
                return true;
        }
    }
}
