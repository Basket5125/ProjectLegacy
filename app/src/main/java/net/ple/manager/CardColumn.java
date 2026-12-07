package net.ple.manager;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;

/**
 * Content column that groups whatever a screen adds into flat sections: a section header starts a new section, other
 * views go into the current section. Views tagged {@link Ui#FREE} (banners, ready-made cards) are added as they are.
 * Screens keep calling {@code content.addView(...)} and get the card layout for free.
 */
final class CardColumn extends LinearLayout {

    private LinearLayout card;

    CardColumn(Context c) {
        super(c);
        setOrientation(VERTICAL);
    }

    @Override
    public void addView(View child, int index, ViewGroup.LayoutParams params) {
        Object tag = child.getTag();
        if (tag == Ui.FREE) {
            card = null;
            super.addView(child, index, Ui.blockParams(getContext()));
            return;
        }
        if (tag == Ui.SECTION || card == null) {
            card = Ui.vertical(getContext());
            card.setTag(Ui.FREE);
            super.addView(card, -1, Ui.blockParams(getContext()));
        }
        LinearLayout.LayoutParams lp = params instanceof LinearLayout.LayoutParams
                ? (LinearLayout.LayoutParams) params
                : new LinearLayout.LayoutParams(LayoutParams.FILL_PARENT, LayoutParams.WRAP_CONTENT);
        if (child instanceof Button) {
            lp.topMargin = Ui.dp(getContext(), 8);
        }
        card.addView(child, lp);
    }

    @Override
    public void removeAllViews() {
        card = null;
        super.removeAllViews();
    }
}
