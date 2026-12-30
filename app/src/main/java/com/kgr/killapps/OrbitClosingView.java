package com.kgr.killapps;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.os.PowerManager;
import android.provider.Settings;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.animation.LinearInterpolator;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

/**
 * Native A · Orbit closing & done visualization using Canvas + ValueAnimator + RadialGradient shaders.
 *
 * Guarantees:
 *  - ZERO allocations in onDraw() (all Paint, RectF, Path, Shader, slot arrays pre-allocated).
 *  - Driven ONLY by real ForceStopEngine events (never simulates progress or delays the engine).
 *  - Up to 12 queued app icons orbit the central glass orb; further apps feed into freed slots.
 *  - Active app grows briefly, then spirals into the orb (shrink, turn 140 deg, fade) on SUCCESS.
 *  - Failed or deferred app flies back out to the orbit with a high-contrast warning badge.
 *  - Pauses automatically when hidden, detached, or in power-save mode.
 *  - Respects disabled system animations with static final states.
 */
public final class OrbitClosingView extends View {
    public enum Mode { CLOSING, DONE, COMPACT }

    private static final int MAX_SLOTS = 12;
    private static final int SLOT_IDLE = 0;
    private static final int SLOT_ACTIVE = 1;
    private static final int SLOT_PULL_IN = 2;
    private static final int SLOT_BOUNCE_WARN = 3;
    private static final int SLOT_GONE = 4;

    private static final class OrbitSlot {
        String pkg = "";
        Bitmap bitmap;
        float baseAngle;
        int state = SLOT_GONE;
        float animT; // 0..1
        // Pre-computed draw values (no allocations in onDraw)
        float drawX, drawY, drawScale, drawAlpha, drawRot, drawDepth;
    }

    private ThemeTokens tokens;
    private Mode mode = Mode.CLOSING;

    private final OrbitSlot[] slots = new OrbitSlot[MAX_SLOTS];
    private final int[] drawOrder = new int[MAX_SLOTS];
    private final ArrayDeque<String> overflowQueue = new ArrayDeque<>();

    // Engine-driven counters
    private int totalCount = 0;
    private int doneCount = 0;
    private int keptCount = 0;
    private boolean hadFailures = false;
    private float displayedProgress = 0f;
    private float targetProgress = 0f;
    private String bigCenterText = "0";
    private String smallCenterText = "";

    // Pre-allocated drawing objects (ZERO allocations in onDraw!)
    private final Paint orbitRingPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint haloPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint orbShadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint orbBodyPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint orbSpecPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint orbRimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint arcTrackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint arcActivePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint centerBigPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint centerSmallPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint checkPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tileBgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tileStrokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bmpPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint warnBgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint warnFgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final RectF orbitRect = new RectF();
    private final RectF arcRect = new RectF();
    private final RectF tileRect = new RectF();
    private final RectF bmpDstRect = new RectF();
    private final Rect bmpSrcRect = new Rect();
    private final Path checkPath = new Path();

    private Shader runningOrbShader;
    private Shader doneOrbShader;
    private Shader warnOrbShader;
    private Shader runningHaloShader;
    private Shader doneHaloShader;
    private Shader warnHaloShader;

    private float cx, cy, orbRadius, arcRadius, rx, ry, tileHalf, iconHalf, warnRadius;
    private float spinRad = 0f;
    private float breathePhase = 0f;
    private long lastFrameMs = 0L;
    private ValueAnimator animator;
    private boolean animationsDisabled;
    private boolean powerSave;

    public OrbitClosingView(Context context) {
        this(context, Mode.CLOSING);
    }

    public OrbitClosingView(Context context, Mode initialMode) {
        super(context);
        this.mode = initialMode;
        this.tokens = ThemeTokens.of(context);
        for (int i = 0; i < MAX_SLOTS; i++) {
            slots[i] = new OrbitSlot();
            drawOrder[i] = i;
        }
        initPaints();
        refreshMotionFlags();
    }

    private void initPaints() {
        float d = getResources().getDisplayMetrics().density;

        orbitRingPaint.setStyle(Paint.Style.STROKE);
        orbitRingPaint.setStrokeWidth(Math.max(1f, d));
        orbitRingPaint.setColor(tokens.dark ? 0x29AAB4FF : 0x262143F5);

        orbShadowPaint.setStyle(Paint.Style.FILL);
        orbShadowPaint.setColor(tokens.dark ? 0x66000000 : 0x280B1C7A);

        orbBodyPaint.setStyle(Paint.Style.FILL);

        orbSpecPaint.setStyle(Paint.Style.FILL);
        orbSpecPaint.setColor(0x40FFFFFF);

        orbRimPaint.setStyle(Paint.Style.STROKE);
        orbRimPaint.setStrokeWidth(Math.max(1f, d * 1.2f));
        orbRimPaint.setColor(tokens.dark ? 0x66FFFFFF : 0x80FFFFFF);

        arcTrackPaint.setStyle(Paint.Style.STROKE);
        arcTrackPaint.setStrokeWidth(d * 4f);
        arcTrackPaint.setColor(tokens.orbTrack);

        arcActivePaint.setStyle(Paint.Style.STROKE);
        arcActivePaint.setStrokeWidth(d * 4.2f);
        arcActivePaint.setStrokeCap(Paint.Cap.ROUND);
        arcActivePaint.setColor(tokens.orbArc);

        centerBigPaint.setColor(Color.WHITE);
        centerBigPaint.setTypeface(Typeface.DEFAULT_BOLD);
        centerBigPaint.setTextAlign(Paint.Align.CENTER);

        centerSmallPaint.setColor(0xD8FFFFFF);
        centerSmallPaint.setTypeface(Typeface.DEFAULT);
        centerSmallPaint.setTextAlign(Paint.Align.CENTER);

        checkPaint.setStyle(Paint.Style.STROKE);
        checkPaint.setStrokeCap(Paint.Cap.ROUND);
        checkPaint.setStrokeJoin(Paint.Join.ROUND);
        checkPaint.setColor(Color.WHITE);

        tileBgPaint.setStyle(Paint.Style.FILL);
        tileBgPaint.setColor(tokens.dark ? 0xFF1D2152 : 0xFFFFFFFF);

        tileStrokePaint.setStyle(Paint.Style.STROKE);
        tileStrokePaint.setStrokeWidth(Math.max(1f, d));
        tileStrokePaint.setColor(tokens.dark ? 0x40FFFFFF : 0x220D1120);

        warnBgPaint.setStyle(Paint.Style.FILL);
        warnBgPaint.setColor(tokens.dark ? 0xFFF59E0B : 0xFFD97706);

        warnFgPaint.setColor(Color.WHITE);
        warnFgPaint.setTypeface(Typeface.DEFAULT_BOLD);
        warnFgPaint.setTextAlign(Paint.Align.CENTER);
    }

    public void setThemeTokens(ThemeTokens t) {
        this.tokens = t;
        initPaints();
        rebuildShaders();
        invalidate();
    }

    public void setMode(Mode m) {
        this.mode = m;
        if (m == Mode.DONE) {
            targetProgress = 1f;
            if (animationsDisabled) displayedProgress = 1f;
            smallCenterText = getContext().getString(R.string.orb_kept_count,
                    LocaleFormat.integer(getContext(), keptCount));
            performHapticFeedback(HapticFeedbackConstants.CONFIRM);
        }
        invalidate();
    }

    /** Initialize orbit slots from the real engine queue. */
    public void startRun(List<String> pkgs, int keptAppsCount) {
        mode = (mode == Mode.COMPACT) ? Mode.COMPACT : Mode.CLOSING;
        overflowQueue.clear();
        totalCount = pkgs == null ? 0 : pkgs.size();
        doneCount = 0;
        keptCount = Math.max(0, keptAppsCount);
        hadFailures = false;
        targetProgress = 0f;
        displayedProgress = 0f;
        bigCenterText = LocaleFormat.integer(getContext(), totalCount);
        smallCenterText = getContext().getString(R.string.orb_left_to_close);

        for (int i = 0; i < MAX_SLOTS; i++) {
            slots[i].pkg = "";
            slots[i].bitmap = null;
            slots[i].state = SLOT_GONE;
            slots[i].animT = 0f;
        }

        if (pkgs != null && mode != Mode.COMPACT) {
            int visible = Math.min(MAX_SLOTS, pkgs.size());
            for (int i = 0; i < pkgs.size(); i++) {
                String pkg = pkgs.get(i);
                if (i < visible) {
                    OrbitSlot s = slots[i];
                    s.pkg = pkg;
                    s.bitmap = loadIconBitmap(pkg);
                    s.baseAngle = (float) (i * (Math.PI * 2.0 / Math.max(1, visible)) - Math.PI / 2.0);
                    s.state = SLOT_IDLE;
                    s.animT = 0f;
                } else {
                    overflowQueue.add(pkg);
                }
            }
        }
        refreshMotionFlags();
        startLoopIfAllowed();
        invalidate();
    }

    /** Real engine event: now opening/working on pkg. */
    public void onStepStarted(int done, int total, String pkg) {
        doneCount = done;
        totalCount = Math.max(total, done);
        int left = Math.max(0, totalCount - doneCount);
        bigCenterText = LocaleFormat.integer(getContext(), left);
        smallCenterText = getContext().getString(R.string.orb_left_to_close);
        targetProgress = totalCount > 0 ? (float) doneCount / totalCount : 0f;
        if (animationsDisabled) displayedProgress = targetProgress;

        if (mode != Mode.COMPACT && pkg != null) {
            OrbitSlot s = findSlot(pkg);
            if (s == null) s = assignSlot(pkg);
            if (s != null) {
                s.state = SLOT_ACTIVE;
                s.animT = 0f;
            }
        }
        invalidate();
    }

    /** Real engine event: item finished with real verified status. */
    public void onItemDone(String pkg, EngineStateMachine.Status status, int done, int total) {
        doneCount = done;
        totalCount = Math.max(total, done);
        int left = Math.max(0, totalCount - doneCount);
        bigCenterText = LocaleFormat.integer(getContext(), left);
        targetProgress = totalCount > 0 ? (float) doneCount / totalCount : 1f;
        if (animationsDisabled) displayedProgress = targetProgress;

        boolean ok = status != null && status.ok();
        if (!ok && status != EngineStateMachine.Status.CANCELLED) hadFailures = true;
        if (ok) performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);

        if (mode != Mode.COMPACT && pkg != null) {
            OrbitSlot s = findSlot(pkg);
            if (s != null) {
                if (ok) {
                    if (animationsDisabled) {
                        retireAndRefill(s);
                    } else {
                        s.state = SLOT_PULL_IN;
                        s.animT = 0f;
                    }
                } else {
                    s.state = SLOT_BOUNCE_WARN;
                    s.animT = animationsDisabled ? 1f : 0f;
                }
            }
        }
        invalidate();
    }

    public void showDone(int closed, int kept, int failed, int deferred) {
        mode = Mode.DONE;
        keptCount = Math.max(0, kept);
        hadFailures = (failed > 0 || deferred > 0) && closed == 0;
        targetProgress = 1f;
        displayedProgress = 1f;
        smallCenterText = getContext().getString(R.string.orb_kept_count,
                LocaleFormat.integer(getContext(), keptCount));
        // Clear any leftover active icons into static clean state.
        for (OrbitSlot s : slots) {
            if (s.state == SLOT_ACTIVE || s.state == SLOT_IDLE || s.state == SLOT_PULL_IN) {
                s.state = SLOT_GONE;
            }
        }
        invalidate();
    }

    private OrbitSlot findSlot(String pkg) {
        for (OrbitSlot s : slots) {
            if (s.state != SLOT_GONE && pkg.equals(s.pkg)) return s;
        }
        return null;
    }

    private OrbitSlot assignSlot(String pkg) {
        for (OrbitSlot s : slots) {
            if (s.state == SLOT_GONE) {
                s.pkg = pkg;
                s.bitmap = loadIconBitmap(pkg);
                s.state = SLOT_IDLE;
                s.animT = 0f;
                return s;
            }
        }
        return null;
    }

    private void retireAndRefill(OrbitSlot s) {
        String next = overflowQueue.poll();
        if (next != null) {
            s.pkg = next;
            s.bitmap = loadIconBitmap(next);
            s.state = SLOT_IDLE;
            s.animT = 0f;
        } else {
            s.pkg = "";
            s.bitmap = null;
            s.state = SLOT_GONE;
            s.animT = 0f;
        }
    }

    private Bitmap loadIconBitmap(String pkg) {
        try {
            Drawable dr = getContext().getPackageManager().getApplicationIcon(pkg);
            int sz = Math.max(48, Math.round(44 * getResources().getDisplayMetrics().density));
            if (dr instanceof BitmapDrawable) {
                Bitmap b = ((BitmapDrawable) dr).getBitmap();
                if (b != null && !b.isRecycled()) return b;
            }
            Bitmap bmp = Bitmap.createBitmap(sz, sz, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(bmp);
            dr.setBounds(0, 0, sz, sz);
            dr.draw(c);
            return bmp;
        } catch (Exception e) {
            return null;
        }
    }

    private void refreshMotionFlags() {
        float scale = 1f;
        try {
            scale = Settings.Global.getFloat(getContext().getContentResolver(),
                    Settings.Global.ANIMATOR_DURATION_SCALE, 1f);
        } catch (Exception ignored) {}
        animationsDisabled = (scale <= 0f);
        try {
            PowerManager pm = (PowerManager) getContext().getSystemService(Context.POWER_SERVICE);
            powerSave = pm != null && pm.isPowerSaveMode();
        } catch (Exception ignored) {
            powerSave = false;
        }
    }

    private void startLoopIfAllowed() {
        if (animationsDisabled || powerSave || !isAttachedToWindow() || getVisibility() != VISIBLE) {
            stopLoop();
            return;
        }
        if (animator != null && animator.isRunning()) return;
        lastFrameMs = System.nanoTime() / 1_000_000L;
        animator = ValueAnimator.ofFloat(0f, 1f);
        animator.setDuration(1000L);
        animator.setRepeatCount(ValueAnimator.INFINITE);
        animator.setInterpolator(new LinearInterpolator());
        animator.addUpdateListener(a -> {
            long now = System.nanoTime() / 1_000_000L;
            float dt = Math.min(0.05f, Math.max(0.001f, (now - lastFrameMs) / 1000f));
            lastFrameMs = now;
            advanceAnimation(dt);
            invalidate();
        });
        animator.start();
    }

    private void stopLoop() {
        if (animator != null) {
            animator.cancel();
            animator = null;
        }
    }

    private void advanceAnimation(float dt) {
        spinRad += dt * 0.14f;
        if (spinRad > Math.PI * 2.0) spinRad -= (float) (Math.PI * 2.0);
        breathePhase += dt * 1.57f; // ~4s full breath cycle
        if (breathePhase > Math.PI * 2.0) breathePhase -= (float) (Math.PI * 2.0);

        // Smooth progress ring catch-up
        displayedProgress += (targetProgress - displayedProgress) * Math.min(1f, dt * 10f);

        for (OrbitSlot s : slots) {
            if (s.state == SLOT_ACTIVE) {
                // Brief pop-up while active (0 -> 1 in 180ms)
                s.animT = Math.min(1f, s.animT + dt * 5.5f);
            } else if (s.state == SLOT_PULL_IN) {
                // Smooth spiral pull-in (0 -> 1 in 320ms, never blocks engine!)
                s.animT += dt * 3.1f;
                if (s.animT >= 1f) {
                    retireAndRefill(s);
                }
            } else if (s.state == SLOT_BOUNCE_WARN) {
                s.animT = Math.min(1f, s.animT + dt * 4.0f);
            }
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        refreshMotionFlags();
        startLoopIfAllowed();
    }

    @Override
    protected void onDetachedFromWindow() {
        stopLoop();
        super.onDetachedFromWindow();
    }

    @Override
    protected void onVisibilityChanged(View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        if (visibility == VISIBLE) {
            refreshMotionFlags();
            startLoopIfAllowed();
        } else {
            stopLoop();
        }
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (w <= 0 || h <= 0) return;
        float d = getResources().getDisplayMetrics().density;
        cx = w * 0.5f;
        cy = h * 0.5f;
        float minDim = Math.min(w, h);

        if (mode == Mode.COMPACT) {
            orbRadius = minDim * 0.36f;
            arcRadius = orbRadius * 1.18f;
            rx = 0f;
            ry = 0f;
        } else {
            orbRadius = Math.min(d * 66f, minDim * 0.21f);
            arcRadius = orbRadius * 1.18f;
            rx = Math.min(w * 0.39f, d * 144f);
            ry = Math.min(h * 0.40f, d * 164f);
        }

        tileHalf = Math.min(d * 26f, minDim * 0.075f);
        iconHalf = tileHalf * 0.72f;
        warnRadius = tileHalf * 0.36f;

        orbitRect.set(cx - rx, cy - ry, cx + rx, cy + ry);
        arcRect.set(cx - arcRadius, cy - arcRadius, cx + arcRadius, cy + arcRadius);

        centerBigPaint.setTextSize(orbRadius * (mode == Mode.COMPACT ? 0.58f : 0.54f));
        centerSmallPaint.setTextSize(Math.max(d * 10f, orbRadius * 0.17f));
        warnFgPaint.setTextSize(warnRadius * 1.35f);
        checkPaint.setStrokeWidth(Math.max(d * 3f, orbRadius * 0.10f));

        checkPath.reset();
        checkPath.moveTo(cx - orbRadius * 0.30f, cy - orbRadius * 0.04f);
        checkPath.lineTo(cx - orbRadius * 0.08f, cy + orbRadius * 0.18f);
        checkPath.lineTo(cx + orbRadius * 0.32f, cy - orbRadius * 0.24f);

        rebuildShaders();
    }

    private void rebuildShaders() {
        if (orbRadius <= 0f) return;
        float hlX = cx - orbRadius * 0.36f;
        float hlY = cy - orbRadius * 0.52f;
        runningOrbShader = new RadialGradient(
                hlX, hlY, orbRadius * 1.65f,
                new int[]{tokens.orbHi, tokens.orbMid, tokens.orbLo},
                new float[]{0f, 0.42f, 1f},
                Shader.TileMode.CLAMP);
        doneOrbShader = new RadialGradient(
                hlX, hlY, orbRadius * 1.65f,
                new int[]{tokens.orbDoneHi, tokens.orbDoneMid, tokens.orbDoneLo},
                new float[]{0f, 0.42f, 1f},
                Shader.TileMode.CLAMP);
        warnOrbShader = new RadialGradient(
                hlX, hlY, orbRadius * 1.65f,
                new int[]{0xFFFDE68A, 0xFFD97706, 0xFF78350F},
                new float[]{0f, 0.42f, 1f},
                Shader.TileMode.CLAMP);

        int haloColor = tokens.dark ? 0x997058FF : 0x552143F5;
        int doneHaloColor = tokens.dark ? 0x8C28E6A0 : 0x550F9F6E;
        int warnHaloColor = tokens.dark ? 0x8CF59E0B : 0x55D97706;
        runningHaloShader = new RadialGradient(
                cx, cy, orbRadius * 1.75f,
                new int[]{haloColor, 0x00000000},
                new float[]{0.25f, 1f},
                Shader.TileMode.CLAMP);
        doneHaloShader = new RadialGradient(
                cx, cy, orbRadius * 1.75f,
                new int[]{doneHaloColor, 0x00000000},
                new float[]{0.25f, 1f},
                Shader.TileMode.CLAMP);
        warnHaloShader = new RadialGradient(
                cx, cy, orbRadius * 1.75f,
                new int[]{warnHaloColor, 0x00000000},
                new float[]{0.25f, 1f},
                Shader.TileMode.CLAMP);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (orbRadius <= 0f) return;

        // 1. Subtle elliptical orbit track
        if (mode != Mode.COMPACT && rx > 0f && ry > 0f) {
            canvas.drawOval(orbitRect, orbitRingPaint);
        }

        // 2. Compute all slot transforms & sort back-to-front by depth (insertion sort, 0 allocations)
        int activeCount = 0;
        if (mode != Mode.COMPACT) {
            for (int i = 0; i < MAX_SLOTS; i++) {
                OrbitSlot s = slots[i];
                if (s.state == SLOT_GONE) continue;
                float a = s.baseAngle + (animationsDisabled ? 0f : spinRad);
                float x = cx + (float) Math.cos(a) * rx;
                float y = cy + (float) Math.sin(a) * ry;
                float depth = ((float) Math.sin(a) + 1f) * 0.5f;
                float sc = 0.84f + depth * 0.20f;
                float alpha = 0.82f + depth * 0.18f;
                float rot = 0f;

                if (s.state == SLOT_ACTIVE) {
                    sc *= (1f + 0.22f * s.animT);
                    depth = 1.5f; // front of orb
                } else if (s.state == SLOT_PULL_IN) {
                    float f = s.animT;
                    float e = (float) Math.pow(f, 2.1);
                    x += (cx - x) * e;
                    y += (cy - y) * e;
                    rot = e * 140f;
                    sc *= Math.max(0.08f, 1.22f - e * 1.10f);
                    alpha *= Math.max(0f, 1f - e * 0.85f);
                    depth = 1.6f;
                } else if (s.state == SLOT_BOUNCE_WARN) {
                    // Fly back out with gentle recoil
                    float recoil = (float) Math.sin(s.animT * Math.PI) * 14f;
                    x += (x - cx) * (recoil / Math.max(1f, rx));
                    y += (y - cy) * (recoil / Math.max(1f, ry));
                    depth = 1.4f;
                }

                s.drawX = x;
                s.drawY = y;
                s.drawScale = sc;
                s.drawAlpha = alpha;
                s.drawRot = rot;
                s.drawDepth = depth;
                drawOrder[activeCount++] = i;
            }
            for (int i = 1; i < activeCount; i++) {
                int key = drawOrder[i];
                float keyD = slots[key].drawDepth;
                int j = i - 1;
                while (j >= 0 && slots[drawOrder[j]].drawDepth > keyD) {
                    drawOrder[j + 1] = drawOrder[j];
                    j--;
                }
                drawOrder[j + 1] = key;
            }
        }

        // 3. Draw rear orbiting icons (depth < 0.55)
        int split = 0;
        while (split < activeCount && slots[drawOrder[split]].drawDepth < 0.55f) {
            drawSlot(canvas, slots[drawOrder[split]]);
            split++;
        }

        // 4. Draw central breathing halo + glass orb + progress ring
        boolean isDone = (mode == Mode.DONE);
        boolean isWarnDone = isDone && hadFailures;
        float breath = (animationsDisabled || powerSave) ? 1f : (1f + 0.06f * (float) Math.sin(breathePhase));
        canvas.save();
        canvas.scale(breath, breath, cx, cy);
        haloPaint.setShader(isWarnDone ? warnHaloShader : (isDone ? doneHaloShader : runningHaloShader));
        canvas.drawCircle(cx, cy, orbRadius * 1.72f, haloPaint);
        canvas.restore();

        // Soft drop shadow
        canvas.drawCircle(cx, cy + orbRadius * 0.14f, orbRadius * 0.98f, orbShadowPaint);

        // Glass orb body
        orbBodyPaint.setShader(isWarnDone ? warnOrbShader : (isDone ? doneOrbShader : runningOrbShader));
        canvas.drawCircle(cx, cy, orbRadius, orbBodyPaint);

        // Subtle top-left glass specular highlight
        canvas.drawCircle(cx - orbRadius * 0.28f, cy - orbRadius * 0.30f, orbRadius * 0.26f, orbSpecPaint);
        canvas.drawCircle(cx, cy, orbRadius - orbRimPaint.getStrokeWidth() * 0.5f, orbRimPaint);

        // Progress ring track & active arc
        canvas.drawCircle(cx, cy, arcRadius, arcTrackPaint);
        arcActivePaint.setColor(isWarnDone ? tokens.warning : (isDone ? tokens.orbArcDone : tokens.orbArc));
        float sweep = 360f * Math.max(0f, Math.min(1f, displayedProgress));
        if (sweep > 0.5f) {
            canvas.drawArc(arcRect, -90f, sweep, false, arcActivePaint);
        }

        // Center glyph / count
        if (isWarnDone) {
            canvas.drawText("!", cx, cy + centerBigPaint.getTextSize() * 0.18f, centerBigPaint);
            if (mode != Mode.COMPACT && smallCenterText != null && !smallCenterText.isEmpty()) {
                canvas.drawText(smallCenterText, cx, cy + orbRadius * 0.54f, centerSmallPaint);
            }
        } else if (isDone) {
            canvas.drawPath(checkPath, checkPaint);
            if (mode != Mode.COMPACT && smallCenterText != null && !smallCenterText.isEmpty()) {
                canvas.drawText(smallCenterText, cx, cy + orbRadius * 0.54f, centerSmallPaint);
            }
        } else {
            float bigY = mode == Mode.COMPACT
                    ? cy + centerBigPaint.getTextSize() * 0.34f
                    : cy + centerBigPaint.getTextSize() * 0.14f;
            canvas.drawText(bigCenterText, cx, bigY, centerBigPaint);
            if (mode != Mode.COMPACT && smallCenterText != null && !smallCenterText.isEmpty()) {
                canvas.drawText(smallCenterText, cx, cy + orbRadius * 0.48f, centerSmallPaint);
            }
        }

        // 5. Draw front orbiting icons (depth >= 0.55, including active/pull-in icons)
        for (int i = split; i < activeCount; i++) {
            drawSlot(canvas, slots[drawOrder[i]]);
        }
    }

    private void drawSlot(Canvas canvas, OrbitSlot s) {
        int a = Math.max(0, Math.min(255, Math.round(s.drawAlpha * 255f)));
        if (a <= 2) return;

        canvas.save();
        canvas.translate(s.drawX, s.drawY);
        if (s.drawRot != 0f) canvas.rotate(s.drawRot);
        canvas.scale(s.drawScale, s.drawScale);

        tileBgPaint.setAlpha(a);
        tileStrokePaint.setAlpha(a);
        tileRect.set(-tileHalf, -tileHalf, tileHalf, tileHalf);
        float rad = tileHalf * 0.56f;
        canvas.drawRoundRect(tileRect, rad, rad, tileBgPaint);
        canvas.drawRoundRect(tileRect, rad, rad, tileStrokePaint);

        if (s.bitmap != null && !s.bitmap.isRecycled()) {
            bmpPaint.setAlpha(a);
            bmpSrcRect.set(0, 0, s.bitmap.getWidth(), s.bitmap.getHeight());
            bmpDstRect.set(-iconHalf, -iconHalf, iconHalf, iconHalf);
            canvas.drawBitmap(s.bitmap, bmpSrcRect, bmpDstRect, bmpPaint);
        }

        if (s.state == SLOT_BOUNCE_WARN) {
            float bx = tileHalf - warnRadius * 0.35f;
            float by = -tileHalf + warnRadius * 0.35f;
            warnBgPaint.setAlpha(a);
            warnFgPaint.setAlpha(a);
            canvas.drawCircle(bx, by, warnRadius, warnBgPaint);
            canvas.drawText("!", bx, by + warnFgPaint.getTextSize() * 0.36f, warnFgPaint);
        }

        canvas.restore();
    }
}
