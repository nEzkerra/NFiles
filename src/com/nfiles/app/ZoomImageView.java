package com.nfiles.app;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Matrix;
import android.graphics.PointF;
import android.graphics.drawable.Drawable;
import android.os.SystemClock;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.ViewConfiguration;
import android.view.ViewParent;
import android.view.animation.DecelerateInterpolator;
import android.widget.ImageView;

/**
 * Pure native Android pinch-to-zoom, double-tap, 1x horizontal swipe, and smooth pan ImageView.
 * Designed for 120 Hz Quick Peek, Gallery Swipe, and Fullscreen PDF inspection (zero external deps).
 */
public final class ZoomImageView extends ImageView {

    public interface OnZoomChangeListener {
        void onZoomChanged(float scale);
    }

    public interface OnSwipeListener {
        boolean onSwipeNext();
        boolean onSwipePrev();
    }

    private final Matrix drawMatrix = new Matrix();
    private final float[] mValues = new float[9];

    private float currentZoom = 1f;
    private float maxZoom = 5f;

    private final ScaleGestureDetector scaleDetector;
    private final GestureDetector gestureDetector;
    private final PointF lastTouch = new PointF();
    private final int touchSlop;
    private int activePointerId = MotionEvent.INVALID_POINTER_ID;
    private boolean dragging = false;
    private boolean scaling = false;
    private float lastFocusX = 0f;
    private float lastFocusY = 0f;

    private float swipeStartRawX = 0f;
    private float swipeStartRawY = 0f;
    private long swipeDownMs = 0L;
    private boolean swiping = false;
    private boolean swipeLockedOut = false;

    private ValueAnimator zoomAnim;
    private OnZoomChangeListener zoomListener;
    private OnSwipeListener swipeListener;

    public ZoomImageView(Context ctx) {
        super(ctx);
        setScaleType(ScaleType.MATRIX);
        setCropToPadding(true);
        touchSlop = ViewConfiguration.get(ctx).getScaledTouchSlop();

        scaleDetector = new ScaleGestureDetector(ctx, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override
            public boolean onScaleBegin(ScaleGestureDetector detector) {
                cancelZoomAnim();
                scaling = true;
                dragging = false;
                swiping = false;
                swipeLockedOut = true;
                lastFocusX = detector.getFocusX() - getPaddingLeft();
                lastFocusY = detector.getFocusY() - getPaddingTop();
                setTranslationX(0f);
                setAlpha(1f);
                return true;
            }

            @Override
            public boolean onScale(ScaleGestureDetector detector) {
                float fx = detector.getFocusX() - getPaddingLeft();
                float fy = detector.getFocusY() - getPaddingTop();
                float factor = detector.getScaleFactor();
                float targetZoom = clamp(currentZoom * factor, 1f, maxZoom);
                float appliedFactor = targetZoom / currentZoom;
                if (Math.abs(appliedFactor - 1f) > 0.0001f) {
                    drawMatrix.postScale(appliedFactor, appliedFactor, fx, fy);
                    currentZoom = targetZoom;
                }
                drawMatrix.postTranslate(fx - lastFocusX, fy - lastFocusY);
                lastFocusX = fx;
                lastFocusY = fy;
                fixTranslation();
                setImageMatrix(drawMatrix);
                notifyZoom();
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
                if (swiping) return false;
                float target = currentZoom > 1.25f ? 1f : 2.5f;
                animateZoomTo(target, e.getX() - getPaddingLeft(), e.getY() - getPaddingTop());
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

    public void setOnSwipeListener(OnSwipeListener listener) {
        this.swipeListener = listener;
    }

    public void resetZoom(boolean animate) {
        animate().cancel();
        setTranslationX(0f);
        setAlpha(1f);
        if (animate && Math.abs(currentZoom - 1f) > 0.01f) {
            animateZoomTo(1f, contentWidth() * 0.5f, contentHeight() * 0.5f);
        } else {
            cancelZoomAnim();
            fitImageToView();
        }
    }

    @Override
    public void setPadding(int left, int top, int right, int bottom) {
        super.setPadding(left, top, right, bottom);
        if (getWidth() > 0 && getHeight() > 0) {
            post(this::fitImageToView);
        }
    }

    @Override
    public void setImageBitmap(Bitmap bm) {
        animate().cancel();
        setTranslationX(0f);
        setAlpha(1f);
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
            boolean shouldIntercept = event.getPointerCount() > 1 || currentZoom > 1.02f || swiping;
            parent.requestDisallowInterceptTouchEvent(shouldIntercept);
        }

        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            // Cancel any in-flight animations BEFORE GestureDetector so onDoubleTap can start zoomAnim cleanly
            animate().cancel();
            setTranslationX(0f);
            setAlpha(1f);
            cancelZoomAnim();
        }

        gestureDetector.onTouchEvent(event);
        scaleDetector.onTouchEvent(event);

        switch (action) {
            case MotionEvent.ACTION_DOWN:
                activePointerId = event.getPointerId(0);
                lastTouch.set(event.getX(), event.getY());
                dragging = currentZoom > 1.02f;
                swipeStartRawX = event.getRawX();
                swipeStartRawY = event.getRawY();
                swipeDownMs = SystemClock.uptimeMillis();
                swiping = false;
                swipeLockedOut = currentZoom > 1.03f || swipeListener == null;
                break;
            case MotionEvent.ACTION_POINTER_DOWN:
                dragging = false;
                swiping = false;
                swipeLockedOut = true;
                setTranslationX(0f);
                setAlpha(1f);
                break;
            case MotionEvent.ACTION_POINTER_UP: {
                int pointerIndex = event.getActionIndex();
                int pointerId = event.getPointerId(pointerIndex);
                int remainIdx = -1;
                if (event.getPointerCount() == 2) {
                    remainIdx = pointerIndex == 0 ? 1 : 0;
                } else if (pointerId == activePointerId) {
                    for (int i = 0; i < event.getPointerCount(); i++) {
                        if (i != pointerIndex) {
                            remainIdx = i;
                            break;
                        }
                    }
                }
                if (remainIdx >= 0) {
                    activePointerId = event.getPointerId(remainIdx);
                    lastTouch.set(event.getX(remainIdx), event.getY(remainIdx));
                    dragging = currentZoom > 1.02f;
                }
                break;
            }
            case MotionEvent.ACTION_MOVE:
                if (!scaling && event.getPointerCount() == 1 && currentZoom > 1.02f) {
                    if (zoomAnim == null || !zoomAnim.isRunning()) {
                        int pIdx = activePointerId != MotionEvent.INVALID_POINTER_ID
                                ? event.findPointerIndex(activePointerId) : 0;
                        if (pIdx < 0) {
                            pIdx = 0;
                            activePointerId = event.getPointerId(0);
                            dragging = false;
                        }
                        float curX = event.getX(pIdx);
                        float curY = event.getY(pIdx);
                        if (!dragging) {
                            lastTouch.set(curX, curY);
                            dragging = true;
                        } else {
                            float dx = curX - lastTouch.x;
                            float dy = curY - lastTouch.y;
                            drawMatrix.postTranslate(dx, dy);
                            fixTranslation();
                            setImageMatrix(drawMatrix);
                            lastTouch.set(curX, curY);
                        }
                    }
                } else if (!scaling && event.getPointerCount() == 1) {
                    lastTouch.set(event.getX(), event.getY());
                    if (!swipeLockedOut && swipeListener != null && currentZoom <= 1.03f
                            && (zoomAnim == null || !zoomAnim.isRunning())) {
                        float dxRaw = event.getRawX() - swipeStartRawX;
                        float dyRaw = event.getRawY() - swipeStartRawY;
                        if (!swiping) {
                            if (Math.hypot(dxRaw, dyRaw) > touchSlop) {
                                if (Math.abs(dxRaw) > Math.abs(dyRaw) * 1.1f) {
                                    swiping = true;
                                    if (parent != null) parent.requestDisallowInterceptTouchEvent(true);
                                } else {
                                    swipeLockedOut = true;
                                }
                            }
                        }
                        if (swiping) {
                            float w = Math.max(1f, getWidth());
                            setTranslationX(dxRaw * 0.85f);
                            setAlpha(Math.max(0.45f, 1f - Math.abs(dxRaw) / (w * 1.45f)));
                        }
                    }
                }
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                dragging = false;
                activePointerId = MotionEvent.INVALID_POINTER_ID;
                if (swiping && action == MotionEvent.ACTION_UP && swipeListener != null) {
                    float dxRaw = event.getRawX() - swipeStartRawX;
                    long elapsed = Math.max(12L, SystemClock.uptimeMillis() - swipeDownMs);
                    float velPxPerSec = (dxRaw / elapsed) * 1000f;
                    float distThresh = Math.max(ThemePalette.dp(getContext(), 56), getWidth() * 0.17f);
                    float velThresh = ThemePalette.dp(getContext(), 550);

                    boolean switched = false;
                    if (dxRaw < -distThresh || velPxPerSec < -velThresh) {
                        switched = swipeListener.onSwipeNext();
                    } else if (dxRaw > distThresh || velPxPerSec > velThresh) {
                        switched = swipeListener.onSwipePrev();
                    }
                    if (!switched) {
                        animate().translationX(0f).alpha(1f).setDuration(170L)
                                .setInterpolator(UiKit.EASE_OUT).start();
                    }
                } else if (swiping) {
                    animate().translationX(0f).alpha(1f).setDuration(160L)
                            .setInterpolator(UiKit.EASE_OUT).start();
                }
                swiping = false;
                if (parent != null && currentZoom <= 1.02f) {
                    parent.requestDisallowInterceptTouchEvent(false);
                }
                break;
            default:
                break;
        }
        return true;
    }

    private int contentWidth() {
        return Math.max(0, getWidth() - getPaddingLeft() - getPaddingRight());
    }

    private int contentHeight() {
        return Math.max(0, getHeight() - getPaddingTop() - getPaddingBottom());
    }

    private void fitImageToView() {
        Drawable d = getDrawable();
        int vw = contentWidth();
        int vh = contentHeight();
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
        int vw = contentWidth();
        int vh = contentHeight();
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
