package com.nfiles.app;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Matrix;
import android.graphics.PointF;
import android.graphics.drawable.Drawable;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.ViewParent;
import android.view.animation.DecelerateInterpolator;
import android.widget.ImageView;

/**
 * Pure native Android pinch-to-zoom, double-tap, and smooth pan ImageView (zero external deps).
 * Designed for 120 Hz Quick Peek and Fullscreen image inspection.
 */
public final class ZoomImageView extends ImageView {

    public interface OnZoomChangeListener {
        void onZoomChanged(float scale);
    }

    private final Matrix drawMatrix = new Matrix();
    private final float[] mValues = new float[9];

    private float currentZoom = 1f;
    private float maxZoom = 5f;

    private final ScaleGestureDetector scaleDetector;
    private final GestureDetector gestureDetector;
    private final PointF lastTouch = new PointF();
    private boolean dragging = false;
    private boolean scaling = false;

    private ValueAnimator zoomAnim;
    private OnZoomChangeListener zoomListener;

    public ZoomImageView(Context ctx) {
        super(ctx);
        setScaleType(ScaleType.MATRIX);

        scaleDetector = new ScaleGestureDetector(ctx, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override
            public boolean onScaleBegin(ScaleGestureDetector detector) {
                cancelZoomAnim();
                scaling = true;
                return true;
            }

            @Override
            public boolean onScale(ScaleGestureDetector detector) {
                float factor = detector.getScaleFactor();
                float targetZoom = clamp(currentZoom * factor, 1f, maxZoom);
                float appliedFactor = targetZoom / currentZoom;
                if (Math.abs(appliedFactor - 1f) > 0.0001f) {
                    drawMatrix.postScale(appliedFactor, appliedFactor, detector.getFocusX(), detector.getFocusY());
                    currentZoom = targetZoom;
                    fixTranslation();
                    setImageMatrix(drawMatrix);
                    notifyZoom();
                }
                return true;
            }

            @Override
            public void onScaleEnd(ScaleGestureDetector detector) {
                scaling = false;
                if (currentZoom < 1.02f) {
                    resetZoom(true);
                }
            }
        });

        gestureDetector = new GestureDetector(ctx, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onDoubleTap(MotionEvent e) {
                float target = currentZoom > 1.25f ? 1f : 2.5f;
                animateZoomTo(target, e.getX(), e.getY());
                return true;
            }
        });
    }

    public void setMaxZoom(float maxZoom) {
        this.maxZoom = Math.max(2f, maxZoom);
    }

    public void setOnZoomChangeListener(OnZoomChangeListener listener) {
        this.zoomListener = listener;
    }

    public void resetZoom(boolean animate) {
        if (animate && Math.abs(currentZoom - 1f) > 0.01f) {
            animateZoomTo(1f, getWidth() * 0.5f, getHeight() * 0.5f);
        } else {
            cancelZoomAnim();
            fitImageToView();
        }
    }

    @Override
    public void setImageBitmap(Bitmap bm) {
        super.setImageBitmap(bm);
        post(this::fitImageToView);
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (w > 0 && h > 0) {
            fitImageToView();
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (getDrawable() == null) return super.onTouchEvent(event);

        ViewParent parent = getParent();
        if (parent != null) {
            boolean shouldIntercept = event.getPointerCount() > 1 || currentZoom > 1.02f;
            parent.requestDisallowInterceptTouchEvent(shouldIntercept);
        }

        gestureDetector.onTouchEvent(event);
        scaleDetector.onTouchEvent(event);

        int action = event.getActionMasked();
        switch (action) {
            case MotionEvent.ACTION_DOWN:
                cancelZoomAnim();
                lastTouch.set(event.getX(), event.getY());
                dragging = currentZoom > 1.02f;
                break;
            case MotionEvent.ACTION_POINTER_DOWN:
                dragging = false;
                break;
            case MotionEvent.ACTION_MOVE:
                if (!scaling && dragging && event.getPointerCount() == 1 && currentZoom > 1.02f) {
                    float dx = event.getX() - lastTouch.x;
                    float dy = event.getY() - lastTouch.y;
                    drawMatrix.postTranslate(dx, dy);
                    fixTranslation();
                    setImageMatrix(drawMatrix);
                    lastTouch.set(event.getX(), event.getY());
                } else if (!scaling && event.getPointerCount() == 1) {
                    lastTouch.set(event.getX(), event.getY());
                }
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                dragging = false;
                if (parent != null && currentZoom <= 1.02f) {
                    parent.requestDisallowInterceptTouchEvent(false);
                }
                break;
            default:
                break;
        }
        return true;
    }

    private void fitImageToView() {
        Drawable d = getDrawable();
        int vw = getWidth();
        int vh = getHeight();
        if (d == null || vw <= 0 || vh <= 0) return;

        int dw = d.getIntrinsicWidth();
        int dh = d.getIntrinsicHeight();
        if (dw <= 0 || dh <= 0) return;

        float sx = (float) vw / dw;
        float sy = (float) vh / dh;
        float baseScale = Math.min(sx, sy);
        currentZoom = 1f;

        float dx = (vw - dw * baseScale) * 0.5f;
        float dy = (vh - dh * baseScale) * 0.5f;

        drawMatrix.reset();
        drawMatrix.postScale(baseScale, baseScale);
        drawMatrix.postTranslate(dx, dy);
        setImageMatrix(drawMatrix);
        notifyZoom();
    }

    private void animateZoomTo(float targetZoom, float focusX, float focusY) {
        cancelZoomAnim();
        final float startZoom = currentZoom;
        final float endZoom = clamp(targetZoom, 1f, maxZoom);
        final float[] lastStepZoom = {startZoom};

        zoomAnim = ValueAnimator.ofFloat(startZoom, endZoom);
        zoomAnim.setDuration(220L);
        zoomAnim.setInterpolator(new DecelerateInterpolator(2.2f));
        zoomAnim.addUpdateListener(a -> {
            float z = (float) a.getAnimatedValue();
            float step = z / lastStepZoom[0];
            lastStepZoom[0] = z;
            currentZoom = z;
            drawMatrix.postScale(step, step, focusX, focusY);
            fixTranslation();
            setImageMatrix(drawMatrix);
            notifyZoom();
        });
        zoomAnim.start();
    }

    private void cancelZoomAnim() {
        if (zoomAnim != null && zoomAnim.isRunning()) {
            zoomAnim.cancel();
        }
    }

    private void fixTranslation() {
        Drawable d = getDrawable();
        if (d == null) return;
        int vw = getWidth();
        int vh = getHeight();
        if (vw <= 0 || vh <= 0) return;

        drawMatrix.getValues(mValues);
        float transX = mValues[Matrix.MTRANS_X];
        float transY = mValues[Matrix.MTRANS_Y];
        float scaleX = mValues[Matrix.MSCALE_X];
        float scaleY = mValues[Matrix.MSCALE_Y];

        float contentW = d.getIntrinsicWidth() * scaleX;
        float contentH = d.getIntrinsicHeight() * scaleY;

        float fixX = 0f;
        if (contentW <= vw) {
            fixX = (vw - contentW) * 0.5f - transX;
        } else {
            if (transX > 0f) fixX = -transX;
            else if (transX + contentW < vw) fixX = vw - (transX + contentW);
        }

        float fixY = 0f;
        if (contentH <= vh) {
            fixY = (vh - contentH) * 0.5f - transY;
        } else {
            if (transY > 0f) fixY = -transY;
            else if (transY + contentH < vh) fixY = vh - (transY + contentH);
        }

        if (fixX != 0f || fixY != 0f) {
            drawMatrix.postTranslate(fixX, fixY);
        }
    }

    private void notifyZoom() {
        if (zoomListener != null) {
            zoomListener.onZoomChanged(currentZoom);
        }
    }

    private static float clamp(float val, float min, float max) {
        return Math.max(min, Math.min(max, val));
    }
}
