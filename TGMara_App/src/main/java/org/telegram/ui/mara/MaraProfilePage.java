package org.telegram.ui.mara;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.ShapeDrawable;
import android.graphics.drawable.shapes.RoundRectShape;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import dev.enodia.spaces.ui.identity.IdentityMark;
import dev.enodia.spaces.ui.identity.IdentityPresentation;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.AvatarGlassBackdrop;
import org.telegram.ui.Components.TypefaceSpan;
import org.telegram.ui.Components.blur3.utils.Blur3Utils;

import static org.telegram.ui.mara.MaraProfilePalette.*;

final class MaraProfilePage {
    final MaraProfileWidgets widgets;
    private final Context context;
    private final IdentityMark.Artwork artwork;
    private final boolean russian;
    private final BaseFragment owner;

    MaraProfilePage(Context context, IdentityMark.Artwork artwork) {
        this(context, artwork, null);
    }

    MaraProfilePage(Context context, IdentityMark.Artwork artwork, BaseFragment owner) {
        this.context = context;
        this.artwork = artwork;
        this.owner = owner;
        russian = "ru".equals(LocaleController.getInstance().getCurrentLocale().getLanguage());
        widgets = new MaraProfileWidgets(context, new MaraProfilePalette(0));
    }

    String label(String key) {
        switch (key) {
            case "menu": return text("Меню профиля", "Profile menu");
            case "edit": return text("Редактировать", "Edit");
            case "share": return text("Поделиться профилем", "Share profile");
            case "spaces": return text("Сообщества", "Communities");
            case "saved": return text("Избранное", "Saved");
            case "media": return text("Медиа", "Media");
            case "assistant": return text("Ассистент", "Assistant");
            case "wall": return text("Стена", "Wall");
            case "about": return text("О себе", "About");
            case "career": return text("Карьера", "Career");
            case "no_posts": return text("Пока нет публикаций", "No posts yet");
            case "current_work": return text("Текущая работа", "Current role");
            case "work_history": return text("Опыт работы", "Work experience");
            case "skills": return text("Навыки", "Skills");
            case "open_work": return text("Открыта к сотрудничеству", "Open to collaboration");
            case "cooperation": return text("Интересные проекты и новые знакомства", "Interesting projects and new connections");
            case "new_post": return text("Что нового?", "What’s new?");
            case "career_position": return text("Должность", "Position");
            case "career_company": return text("Компания", "Company");
            case "career_period": return text("Период", "Period");
            case "career_portfolio": return text("Портфолио / проекты", "Portfolio / projects");
            case "career_recommendations": return text("Рекомендации", "Recommendations");
            default: return "";
        }
    }

    View header(IdentityPresentation identity, String username, String occupation,
                Runnable edit, Runnable share, Consumer<View> menu) {
        LinearLayout header = widgets.column();
        header.setGravity(Gravity.CENTER_HORIZONTAL);
        header.setPadding(widgets.dp(14), widgets.dp(15), widgets.dp(14), widgets.dp(12));
        FrameLayout surface = new FrameLayout(context);
        MaraLocalProfiles.Profile selectedProfile = owner == null ? null : MaraLocalProfiles.activeProfile(owner.getCurrentAccount());
        final int headerAccent = selectedProfile == null ? ACCENT : selectedProfile.color;
        float radius = widgets.dp(25);
        ShapeDrawable glow = new ShapeDrawable(new RoundRectShape(
                new float[]{radius, radius, radius, radius, radius, radius, radius, radius}, null, null));
        glow.setShaderFactory(new ShapeDrawable.ShaderFactory() {
            @Override public Shader resize(int width, int height) {
                if (width <= 0 || height <= 0) return null;
                RadialGradient gradient = new RadialGradient(0, 0, 1, androidx.core.graphics.ColorUtils.setAlphaComponent(headerAccent, 28), androidx.core.graphics.ColorUtils.setAlphaComponent(headerAccent, 0), Shader.TileMode.CLAMP);
                float centerX = width * .9f;
                float farthest = (float) Math.sqrt(2) * .72f;
                Matrix matrix = new Matrix();
                matrix.setScale(centerX * farthest, height * farthest);
                matrix.postTranslate(centerX, 0);
                gradient.setLocalMatrix(matrix);
                return gradient;
            }
        });
        int headerGlass = selectedProfile == null ? PROFILE_GLASS : androidx.core.graphics.ColorUtils.blendARGB(PROFILE_GLASS, headerAccent, .08f);
        surface.setBackground(new LayerDrawable(new Drawable[]{widgets.panel(headerGlass, 25), glow}));
        surface.addView(header, new FrameLayout.LayoutParams(-1, -2));
        ImageButton more = iconButton("more", label("menu"), null);
        more.setImageResource(R.drawable.ic_ab_other);
        more.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        more.setPadding(widgets.dp(8), widgets.dp(8), widgets.dp(8), widgets.dp(8));
        more.setColorFilter(MaraColors.muted());
        more.setOnClickListener(menu == null ? null : view -> menu.accept(view));
        more.setEnabled(menu != null);
        more.setBackground(Theme.getSelectorDrawable(false));
        FrameLayout.LayoutParams morePosition = new FrameLayout.LayoutParams(widgets.dp(36), widgets.dp(36), Gravity.TOP | Gravity.END);
        morePosition.topMargin = widgets.dp(5);
        morePosition.setMarginEnd(widgets.dp(8));
        surface.addView(more, morePosition);
        if (owner != null) {
            FrameLayout.LayoutParams quietPosition = new FrameLayout.LayoutParams(widgets.dp(36), widgets.dp(36), Gravity.TOP | Gravity.END);
            quietPosition.topMargin = widgets.dp(5);
            quietPosition.setMarginEnd(widgets.dp(48));
            surface.addView(MaraProfileQuiet.bell(owner), quietPosition);
        }

        List<MaraLocalProfiles.Profile> profiles = owner == null ? java.util.Collections.emptyList()
                : MaraLocalProfiles.profiles(owner.getCurrentAccount());
        ArrayList<Integer> rearColors = new ArrayList<>(2);
        if (selectedProfile != null) rearColors.add(ACCENT);
        for (MaraLocalProfiles.Profile profile : profiles) {
            if (rearColors.size() == 2) break;
            if (selectedProfile == null || !profile.id.equals(selectedProfile.id)) rearColors.add(profile.color);
        }
        View avatar = selectedProfile == null ? IdentityMark.profileAvatar(context, identity, artwork, 72, null, null)
                : roleAvatar(selectedProfile, 72);
        View photo = ((FrameLayout) avatar).getChildAt(0);
        int diameter = widgets.dp(72);
        int inset = (avatar.getLayoutParams().width - diameter) / 2;
        int overhang = owner == null ? 0 : widgets.dp(3);
        int trailing = Math.max(inset, overhang);
        int stackOffset = widgets.dp(8 * rearColors.size());
        int leftInset = rearColors.isEmpty() ? trailing : Math.max(0, inset - stackOffset);
        int frontLeft = leftInset + stackOffset;
        int frontTop = widgets.dp(4 * rearColors.size());
        AvatarGlassBackdrop[] photoBackdrop = new AvatarGlassBackdrop[1];
        FrameLayout avatarSlot = new FrameLayout(context) {
            @Override public void onDescendantInvalidated(View child, View target) {
                if (photoBackdrop[0] != null && target == photo) photoBackdrop[0].invalidateCapture();
                super.onDescendantInvalidated(child, target);
            }
        };
        avatarSlot.setClipChildren(false);
        for (int i = rearColors.size() - 1; i >= 0; i--) {
            int size = 68 - i * 4;
            View rear = new View(context);
            rear.setBackground(widgets.panel(blend(PROFILE_GLASS, rearColors.get(i), i == 0 ? .50f : .34f), size));
            rear.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
            FrameLayout.LayoutParams rearPosition = new FrameLayout.LayoutParams(widgets.dp(size), widgets.dp(size), Gravity.TOP | Gravity.LEFT);
            rearPosition.leftMargin = frontLeft - widgets.dp(8 * (i + 1));
            rearPosition.topMargin = frontTop - widgets.dp(4 * (i + 1));
            avatarSlot.addView(rear, rearPosition);
        }
        FrameLayout.LayoutParams face = new FrameLayout.LayoutParams(avatar.getLayoutParams().width,
                avatar.getLayoutParams().height, Gravity.TOP | Gravity.LEFT);
        face.leftMargin = frontLeft - inset;
        face.topMargin = frontTop;
        avatarSlot.addView(avatar, face);
        if (owner != null) {
            int controlSize = widgets.dp(24);
            ImageView control = widgets.icon("down", PRIMARY);
            FrameLayout.LayoutParams position = new FrameLayout.LayoutParams(controlSize, controlSize, Gravity.TOP | Gravity.LEFT);
            position.leftMargin = frontLeft + diameter - controlSize + overhang;
            position.topMargin = frontTop + diameter - controlSize + widgets.dp(1);
            avatarSlot.addView(control, position);
            AvatarGlassBackdrop backdrop = new AvatarGlassBackdrop(avatarSlot, owner.getResourceProvider(),
                    (canvas, capturePosition) -> Blur3Utils.captureRelativeParent((localCanvas, localPosition) -> {
                        int saved = localCanvas.save();
                        localCanvas.clipRect(localPosition);
                        photo.draw(localCanvas);
                        localCanvas.restoreToCount(saved);
                    }, canvas, capturePosition, photo, avatarSlot));
            photoBackdrop[0] = backdrop;
            control.setBackground(backdrop.create(control, widgets.dp(12)));
            control.setPadding(widgets.dp(5), widgets.dp(5), widgets.dp(5), widgets.dp(5));
            backdrop.observeSource(photo instanceof ImageView ? ((ImageView) photo).getDrawable() : photo.getBackground());
            avatarSlot.setBackground(widgets.clickable(Color.TRANSPARENT, 44));
            avatarSlot.setContentDescription(text("Выбрать профиль: ", "Choose profile: ") + MaraLocalProfiles.activeName(owner.getCurrentAccount()));
            avatarSlot.setOnClickListener(view -> MaraProfileActions.chooseProfile(owner, avatarSlot));
            avatar.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        }
        header.addView(avatarSlot, new LinearLayout.LayoutParams(frontLeft + diameter + trailing,
                frontTop + Math.max(diameter + (owner == null ? 0 : widgets.dp(1)), avatar.getLayoutParams().height)));
        View name = IdentityMark.profileName(context, identity, artwork, 20, PRIMARY, null, null);
        if (owner != null && name instanceof LinearLayout) {
            LinearLayout row = (LinearLayout) name;
            for (int i = 0; i < row.getChildCount(); i++) {
                if (!(row.getChildAt(i) instanceof TextView)) continue;
                TextView title = (TextView) row.getChildAt(i);
                if (!TextUtils.equals(title.getText(), identity.name)) continue;
                SpannableStringBuilder caption = new SpannableStringBuilder(identity.name);
                int start = caption.length();
                caption.append(" (").append(MaraLocalProfiles.activeName(owner.getCurrentAccount())).append(")");
                caption.setSpan(new RelativeSizeSpan(.6f), start, caption.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                caption.setSpan(new ForegroundColorSpan(SECONDARY), start, caption.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                caption.setSpan(new TypefaceSpan(android.graphics.Typeface.DEFAULT), start, caption.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                title.setSingleLine(true);
                title.setEllipsize(TextUtils.TruncateAt.END);
                title.setText(caption);
                break;
            }
        }
        if (owner != null && identity.nameGift.isEmpty() && identity.emojiStatus.isEmpty() && name instanceof LinearLayout) {
            View badge = MaraProfileActions.statusBadge(owner);
            if (badge != null) {
                LinearLayout row = (LinearLayout) name;
                row.addView(new android.widget.Space(context), 0,
                        new LinearLayout.LayoutParams(widgets.dp(29), 1));
                LinearLayout.LayoutParams badgePosition = new LinearLayout.LayoutParams(widgets.dp(24), widgets.dp(24));
                badgePosition.setMarginStart(widgets.dp(5));
                row.addView(badge, badgePosition);
            }
        }
        header.addView(name, widgets.spaced(7, 0));
        header.addView(widgets.center(occupation, 12, SECONDARY), widgets.spaced(3, 0));
        if (username != null && !username.isEmpty()) {
            header.addView(widgets.center("@" + username, 11, SECONDARY), widgets.spaced(1, 0));
        }
        LinearLayout actions = widgets.horizontal();
        LinearLayout primary = widgets.horizontal();
        primary.setGravity(Gravity.CENTER);
        primary.setBackground(widgets.primaryAction());
        ImageView symbol = widgets.icon("edit", MaraColors.onAccent());
        primary.addView(symbol, widgets.square(16));
        TextView caption = widgets.center(label("edit"), 13, MaraColors.onAccent());
        caption.setPadding(widgets.dp(6), 0, 0, 0);
        primary.addView(caption, widgets.fit());
        primary.setEnabled(edit != null);
        if (edit != null) primary.setOnClickListener(view -> edit.run());
        actions.addView(primary, new LinearLayout.LayoutParams(0, widgets.dp(38), 1));
        ImageButton shareButton = iconButton("share", label("share"), share);
        shareButton.setBackground(widgets.clickable(PROFILE_GLASS, 24));
        LinearLayout.LayoutParams sharePosition = new LinearLayout.LayoutParams(widgets.dp(44), widgets.dp(38));
        sharePosition.setMarginStart(widgets.dp(8));
        actions.addView(shareButton, sharePosition);
        header.addView(actions, widgets.spaced(11, 0));
        return surface;
    }

    private FrameLayout roleAvatar(MaraLocalProfiles.Profile profile, int size) {
        MaraProfilePalette palette = new MaraProfilePalette(profile == null ? 0 : profile.color);
        FrameLayout ring = new FrameLayout(context);
        ring.setLayoutParams(new FrameLayout.LayoutParams(widgets.dp(size), widgets.dp(size)));
        ring.setBackground(widgets.panel(GradientDrawable.Orientation.TL_BR,
                new int[]{palette.accent, palette.cover}, size));
        int photoSize = size - 4;
        boolean localPhoto = profile != null && MaraLocalProfileAvatars.localFile(owner.getUserConfig().getClientUserId(), profile.avatarPath) != null;
        View photo = localPhoto ? MaraLocalProfileAvatars.profile(owner, profile, photoSize)
                : MaraLocalProfileAvatars.main(owner, photoSize);
        ring.addView(photo, new FrameLayout.LayoutParams(widgets.dp(photoSize), widgets.dp(photoSize), Gravity.CENTER));
        return ring;
    }

    View shortcuts(String selected, Consumer<String> choose, Runnable saved) {
        LinearLayout row = widgets.horizontal();
        shortcut(row, "layers", "spaces", "spaces".equals(selected), () -> choose.accept("spaces"));
        shortcut(row, "bookmark", "saved", false, saved);
        shortcut(row, "image", "media", "media".equals(selected), () -> choose.accept("media"));
        shortcut(row, "bot", "assistant", false, () -> choose.accept("assistant"));
        return row;
    }

    private void shortcut(LinearLayout row, String glyph, String key, boolean selected, Runnable action) {
        LinearLayout item = widgets.column();
        item.setGravity(Gravity.CENTER);
        item.setPadding(widgets.dp(2), widgets.dp(9), widgets.dp(2), widgets.dp(9));
        item.setMinimumHeight(widgets.dp(58));
        item.setBackground(widgets.clickable(selected ? MaraColors.selected() : GLASS, 15));
        item.addView(widgets.icon(glyph, ACCENT), widgets.square(21));
        item.addView(widgets.center(label(key), 10, PRIMARY), widgets.spaced(4, 0));
        item.setSelected(selected);
        item.setContentDescription(label(key));
        item.setEnabled(action != null);
        if (action != null) item.setOnClickListener(view -> action.run());
        LinearLayout.LayoutParams position = new LinearLayout.LayoutParams(0, -1, 1);
        if (row.getChildCount() != 0) position.setMarginStart(widgets.dp(6));
        row.addView(item, position);
    }

    View tabs(String selected, Consumer<String> choose) {
        LinearLayout row = widgets.horizontal();
        row.setPadding(widgets.dp(5), widgets.dp(4), widgets.dp(5), widgets.dp(4));
        row.setBackground(widgets.panel(GLASS, 26));
        for (String key : new String[]{"wall", "about", "career"}) {
            TextView tab = widgets.center(label(key), 12, key.equals(selected) ? ACCENT : SECONDARY);
            tab.setTypeface(AndroidUtilities.bold());
            tab.setSingleLine(true);
            tab.setPadding(widgets.dp(12), widgets.dp(3), widgets.dp(12), widgets.dp(3));
            tab.setBackground(widgets.clickable(android.graphics.Color.TRANSPARENT, 13));
            tab.setFocusable(true);
            tab.setSelected(key.equals(selected));
            tab.setOnClickListener(view -> choose.accept(key));
            row.addView(tab, new LinearLayout.LayoutParams(0, widgets.dp(44), 1));
        }
        return row;
    }

    View career() {
        LinearLayout content = widgets.column();
        TextView note = widgets.text(text("Структура карьеры сохранена. Заполнение и публикация пока не подключены.",
                "The career sections are preserved. Editing and publishing are not connected yet."), 14, SECONDARY, false);
        content.addView(note, widgets.spaced(0, 10));
        careerCard(content, label("current_work"), new String[]{
                label("career_position"), label("career_company"), label("career_period")});
        careerCard(content, label("work_history"), new String[]{
                label("career_position"), label("career_company"), label("career_period")});
        careerCard(content, label("skills"), new String[]{});
        careerCard(content, label("career_portfolio"), new String[]{});
        careerCard(content, label("open_work"), new String[]{label("cooperation")});
        careerCard(content, label("career_recommendations"), new String[]{});
        return content;
    }

    private void careerCard(LinearLayout content, String title, String[] fields) {
        LinearLayout panel = widgets.column();
        panel.setPadding(widgets.dp(13), widgets.dp(12), widgets.dp(13), widgets.dp(12));
        panel.setBackground(widgets.panel(SURFACE, 16));
        panel.addView(widgets.text(title, 16, PRIMARY, true), widgets.full());
        for (String field : fields) {
            TextView label = widgets.text(field, 14, SECONDARY, false);
            label.setEnabled(false);
            panel.addView(label, widgets.spaced(6, 0));
        }
        TextView unavailable = widgets.text(text("Ещё не подключено", "Not connected yet"), 13, SECONDARY, false);
        unavailable.setEnabled(false);
        panel.addView(unavailable, widgets.spaced(8, 0));
        panel.setEnabled(false);
        content.addView(panel, widgets.spaced(0, 8));
    }

    private String text(String ru, String en) {
        return russian ? ru : en;
    }

    View composer(IdentityPresentation identity, Runnable action) {
        LinearLayout row = widgets.horizontal();
        row.setPadding(widgets.dp(10), widgets.dp(6), widgets.dp(12), widgets.dp(6));
        row.setMinimumHeight(widgets.dp(46));
        row.setBackground(widgets.clickable(GLASS, 15));
        row.addView(IdentityMark.avatar(context, identity.withGifts("", ""), artwork, 28), widgets.square(28));
        TextView prompt = widgets.text(label("new_post"), 13, SECONDARY, false);
        prompt.setPadding(widgets.dp(8), 0, widgets.dp(8), 0);
        row.addView(prompt, new LinearLayout.LayoutParams(0, -2, 1));
        row.addView(widgets.icon("image", SECONDARY), widgets.square(21));
        row.setEnabled(action != null);
        if (action != null) row.setOnClickListener(view -> action.run());
        return row;
    }

    private ImageButton iconButton(String glyph, String description, Runnable action) {
        ImageButton view = new ImageButton(context);
        view.setImageDrawable(widgets.glyph(glyph, PRIMARY));
        view.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        view.setContentDescription(description);
        view.setEnabled(action != null);
        if (action != null) view.setOnClickListener(clicked -> action.run());
        return view;
    }
}
