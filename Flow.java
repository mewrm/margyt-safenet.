package cat.mewrm.safe;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;

/** Lays children out left to right and wraps them onto new lines, like text. */
final class Flow extends ViewGroup {
    private final int gapX;
    private final int gapY;

    Flow(Context c, int gapX, int gapY) {
        super(c);
        this.gapX = gapX;
        this.gapY = gapY;
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        int maxW = Math.max(0, View.MeasureSpec.getSize(widthSpec) - getPaddingLeft() - getPaddingRight());
        int x = 0;
        int y = 0;
        int rowH = 0;
        int n = getChildCount();
        for (int i = 0; i < n; i++) {
            View c = getChildAt(i);
            if (c.getVisibility() == View.GONE) continue;
            c.measure(View.MeasureSpec.makeMeasureSpec(maxW, View.MeasureSpec.AT_MOST),
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
            int cw = c.getMeasuredWidth();
            int ch = c.getMeasuredHeight();
            if (x > 0 && x + cw > maxW) {
                x = 0;
                y += rowH + gapY;
                rowH = 0;
            }
            x += cw + gapX;
            if (ch > rowH) rowH = ch;
        }
        int h = y + rowH + getPaddingTop() + getPaddingBottom();
        setMeasuredDimension(View.MeasureSpec.getSize(widthSpec), resolveSize(h, heightSpec));
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        int maxW = Math.max(0, (r - l) - getPaddingLeft() - getPaddingRight());
        int x = 0;
        int y = 0;
        int rowH = 0;
        int n = getChildCount();
        for (int i = 0; i < n; i++) {
            View c = getChildAt(i);
            if (c.getVisibility() == View.GONE) continue;
            int cw = c.getMeasuredWidth();
            int ch = c.getMeasuredHeight();
            if (x > 0 && x + cw > maxW) {
                x = 0;
                y += rowH + gapY;
                rowH = 0;
            }
            int left = getPaddingLeft() + x;
            int top = getPaddingTop() + y;
            c.layout(left, top, left + cw, top + ch);
            x += cw + gapX;
            if (ch > rowH) rowH = ch;
        }
    }
}
