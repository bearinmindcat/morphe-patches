package org.ungoogled.ui;

import android.content.Context;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.ViewConfiguration;
import android.widget.RelativeLayout;

/**
 * Navigation's media controls card (issue #330): a horizontal swipe switches the panel to the next or previous
 * media app, by clicking that app's icon in the row below -- the same tap-to-open the row already offers. Taps on
 * the card's own controls (play/pause, Browse) and vertical drags (the sheet's own gesture) are left alone,
 * intercepted only once a drag is clearly horizontal -- the same slop-based technique as {@link ScrollRow}, the
 * app row right under this card.
 */
public class SwipeCard extends RelativeLayout {
    private final int slop, minFling, maxFling, minSwipe;
    private VelocityTracker velocity;
    private float downX, downY;
    private boolean dragging;

    public SwipeCard(Context context) {
        this(context, null);
    }

    public SwipeCard(Context context, AttributeSet attrs) {
        super(context, attrs);
        ViewConfiguration vc = ViewConfiguration.get(context);
        slop = vc.getScaledTouchSlop();
        minFling = vc.getScaledMinimumFlingVelocity();
        maxFling = vc.getScaledMaximumFlingVelocity();
        minSwipe = Math.round(56 * context.getResources().getDisplayMetrics().density);
    }

    @Override
    public boolean onInterceptTouchEvent(MotionEvent e) {
        if (!Shapes.MEDIA_SWIPE) return super.onInterceptTouchEvent(e);
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = e.getX();
                downY = e.getY();
                dragging = false;
                track(e, true);
                return false;
            case MotionEvent.ACTION_MOVE:
                track(e, false);
                float dx = Math.abs(e.getX() - downX), dy = Math.abs(e.getY() - downY);
                if (dx > slop && dx > dy) {
                    dragging = true;
                    if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                }
                return dragging;
            default:
                if (e.getActionMasked() == MotionEvent.ACTION_UP || e.getActionMasked() == MotionEvent.ACTION_CANCEL) dragging = false;
                return false;
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (!Shapes.MEDIA_SWIPE) return super.onTouchEvent(e);
        track(e, e.getActionMasked() == MotionEvent.ACTION_DOWN);
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = e.getX();
                downY = e.getY();
                return true;
            case MotionEvent.ACTION_MOVE:
                if (!dragging && Math.abs(e.getX() - downX) > slop) {
                    dragging = true;
                    if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                }
                return true;
            case MotionEvent.ACTION_UP: {
                boolean was = dragging;
                dragging = false;
                float dx = e.getX() - downX;
                int vx = 0;
                if (velocity != null) {
                    velocity.computeCurrentVelocity(1000, maxFling);
                    vx = (int) velocity.getXVelocity();
                    velocity.recycle();
                    velocity = null;
                }
                if (was && (Math.abs(dx) > minSwipe || Math.abs(vx) > minFling)) {
                    if (android.util.Log.isLoggable("UA", android.util.Log.DEBUG)) {
                        android.util.Log.d("UA", "media swipe: dx " + dx + ", vx " + vx);
                    }
                    MediaApps.switchApp(getContext(), dx < 0 ? 1 : -1);
                }
                return was;
            }
            case MotionEvent.ACTION_CANCEL:
                dragging = false;
                if (velocity != null) {
                    velocity.recycle();
                    velocity = null;
                }
                return true;
            default:
                return true;
        }
    }

    private void track(MotionEvent e, boolean restart) {
        if (velocity == null || restart) {
            if (velocity != null) velocity.recycle();
            velocity = VelocityTracker.obtain();
        }
        velocity.addMovement(e);
    }
}
