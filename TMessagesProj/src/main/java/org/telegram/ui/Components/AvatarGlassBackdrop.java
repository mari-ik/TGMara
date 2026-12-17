package org.telegram.ui.Components;

import android.graphics.drawable.Drawable;
import android.os.Build;
import android.view.View;
import android.widget.FrameLayout;

import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.blur3.capture.IBlur3Capture;
import org.telegram.ui.Components.blur3.drawable.BlurredBackgroundDrawable;
import org.telegram.ui.Components.blur3.drawable.color.impl.BlurredBackgroundProviderImpl;
import org.telegram.utils.glass.BaseFragmentSimpleGlass;
import org.telegram.utils.glass.GlassEngine;

public final class AvatarGlassBackdrop {
    private final FrameLayout root;
    private final Theme.ResourcesProvider resourcesProvider;
    private final GlassEngine engine = new GlassEngine();
    private final BaseFragmentSimpleGlass glass;
    private boolean attached;
    private Drawable observedSource;
    private Drawable.Callback sourceCallback;
    private final Drawable.Callback sourceObserver = new Drawable.Callback() {
        @Override public void invalidateDrawable(Drawable who) {
            invalidateCapture();
            if (sourceCallback != null) sourceCallback.invalidateDrawable(who);
        }

        @Override public void scheduleDrawable(Drawable who, Runnable what, long when) {
            if (sourceCallback != null) sourceCallback.scheduleDrawable(who, what, when);
        }

        @Override public void unscheduleDrawable(Drawable who, Runnable what) {
            if (sourceCallback != null) sourceCallback.unscheduleDrawable(who, what);
        }
    };

    public AvatarGlassBackdrop(FrameLayout root, Theme.ResourcesProvider resourcesProvider, IBlur3Capture photoCapture) {
        this.root = root;
        this.resourcesProvider = resourcesProvider;
        glass = new BaseFragmentSimpleGlass(engine, () -> Theme.getColor(Theme.key_windowBackgroundGray, resourcesProvider));
        glass.setViews(root, (View) null, resourcesProvider);
        glass.setCapture(photoCapture);
        root.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View view) { attach(); }
            @Override public void onViewDetachedFromWindow(View view) { detach(); }
        });
        if (root.isAttachedToWindow()) attach();
    }

    public BlurredBackgroundDrawable create(View drawableOwner, float radiusPx) {
        return glass.frostedFactory.create(drawableOwner, BlurredBackgroundProviderImpl.simpleActionBar(resourcesProvider))
                .setRadius(radiusPx);
    }

    public void observeSource(Drawable source) {
        restoreSourceCallback();
        observedSource = source;
        if (attached) observeSourceCallback();
        invalidateCapture();
    }

    public void invalidateCapture() {
        if (attached && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && GlassEngine.getCurrentGlassSettings().isBlurEnabled) {
            engine.invalidate();
        }
    }

    public void attach() {
        if (attached) return;
        attached = true;
        engine.setRoot(root);
        observeSourceCallback();
        engine.invalidate();
    }

    public void detach() {
        if (!attached) return;
        attached = false;
        restoreSourceCallback();
        engine.setRoot(null);
    }

    private void observeSourceCallback() {
        if (observedSource != null && observedSource.getCallback() != sourceObserver) {
            sourceCallback = observedSource.getCallback();
            observedSource.setCallback(sourceObserver);
        }
    }

    private void restoreSourceCallback() {
        if (observedSource != null && observedSource.getCallback() == sourceObserver) {
            observedSource.setCallback(sourceCallback);
        }
        sourceCallback = null;
    }
}
